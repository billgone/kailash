/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SeedOrderTestSpec;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlotServiceIdempotencyTest {

  private SlotDriver driver;
  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder()
            .registerSubtypes(EngineTestSlotSpec.class, SeedOrderTestSpec.class)
            .build());
  }

  @BeforeEach
  void setUp() {
    driver = mock(SlotDriver.class);
    service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            LoopbackRepositories.slotRepository(),
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            mock(InstanceService.class),
            mock(InstanceRepository.class),
            mock(CredentialGroupRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(mock(RelayLifecycle.class)),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }

  private SlotEntity row(SlotStatus status, Instant expiresAt, SlotSpec spec) {
    SlotEntity e = new SlotEntity();
    e.setSlotId("slot-hit-1");
    e.setCategory("engine-test");
    e.setStatus(status);
    e.setExpiresAt(expiresAt);
    e.setSpec(spec);
    e.setCallerApp("it");
    e.setCallerRun("it");
    e.setResourceName("res");
    e.setConnection(new EngineTestConnection());
    e.setCreatedAt(Instant.now().minusSeconds(60));
    e.setStateChangedAt(Instant.now());
    return e;
  }

  @Test
  void poolSelectionDoesNotAffectIdempotencyEquivalence() {
    EngineTestSlotSpec incoming = new EngineTestSlotSpec("idx-1", null);
    EngineTestSlotSpec persisted = new EngineTestSlotSpec("idx-1", null);
    incoming.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(true, null));
    assertThat(service.sameSpec(incoming, persisted)).isTrue();

    persisted.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(null, false));
    assertThat(service.sameSpec(incoming, persisted)).isTrue();
  }

  @Test
  @DisplayName("分流：过期先判（含 RELEASING）→ 410；过渡态 → 409；一致 → Slot；不一致 → 400 带 slotId")
  void dispatchMatrix() {
    SlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    SlotSpec other = new EngineTestSlotSpec("idx-2", null);

    assertThatThrownBy(
            () ->
                service.dispatchIdempotentHit(
                    "k",
                    row(SlotStatus.RELEASING, Instant.now().minusSeconds(1), spec),
                    spec,
                    null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("slot-hit-1")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SLOT_TTL_EXPIRED);

    assertThatThrownBy(
            () ->
                service.dispatchIdempotentHit(
                    "k",
                    row(SlotStatus.ALLOCATING, Instant.now().plusSeconds(600), spec),
                    spec,
                    null))
        .isInstanceOf(ConflictException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);

    Slot hit =
        service.dispatchIdempotentHit(
            "k", row(SlotStatus.PROVISIONED, Instant.now().plusSeconds(600), spec), spec, null);
    assertThat(hit.slotId()).isEqualTo("slot-hit-1");

    assertThatThrownBy(
            () ->
                service.dispatchIdempotentHit(
                    "k",
                    row(SlotStatus.PROVISIONED, Instant.now().plusSeconds(600), spec),
                    other,
                    null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("slot-hit-1")
        .hasMessageContaining("k")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);

    Slot failed =
        service.dispatchIdempotentHit(
            "k", row(SlotStatus.FAILED, Instant.now().plusSeconds(600), spec), spec, null);
    assertThat(failed.status()).isEqualTo(SlotStatus.FAILED);
  }

  @Test
  @DisplayName("键校验：null 过；空串/129 字符/控制字符/非 ASCII → 400 SPEC_FIELD_INVALID")
  void keyValidation() {
    assertThatCode(() -> service.validateIdempotencyKey(null)).doesNotThrowAnyException();
    assertThatCode(() -> service.validateIdempotencyKey("k".repeat(128)))
        .doesNotThrowAnyException();
    for (String valid : new String[] {" ", "~", "k".repeat(127)}) {
      assertThatCode(() -> service.validateIdempotencyKey(valid)).doesNotThrowAnyException();
    }
    for (String bad : new String[] {"", "k".repeat(129), "bad\u0007", "café"}) {
      assertThatThrownBy(() -> service.validateIdempotencyKey(bad))
          .isInstanceOf(BadRequestException.class)
          .extracting("errorCode")
          .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
    }
  }

  @Test
  @DisplayName("sameSpec：树比较字段序无关（嵌套 Map 同值不同键序等价）；不同值不等；null 语义")
  void sameSpecNormalization() {

    SlotSpec a = new EngineTestSlotSpec("idx-1", null);
    SlotSpec b = new EngineTestSlotSpec("idx-1", null);
    SlotSpec c = new EngineTestSlotSpec("idx-2", null);
    assertThat(service.sameSpec(a, b)).as("等值 DTO 必须等价").isTrue();
    assertThat(service.sameSpec(a, c)).isFalse();
    assertThat(service.sameSpec(null, null)).isTrue();
    assertThat(service.sameSpec(a, null)).isFalse();

    Map<String, Object> docA = new LinkedHashMap<>();
    docA.put("host", "h1");
    docA.put("port", 9200);
    Map<String, Object> docAReordered = new LinkedHashMap<>();
    docAReordered.put("port", 9200);
    docAReordered.put("host", "h1");
    assertThat(
            service.sameSpec(
                new SeedOrderTestSpec(List.of(docA)),
                new SeedOrderTestSpec(List.of(docAReordered))))
        .as("同值不同键序的嵌套 Map 文档必须判等价（字段序无关）")
        .isTrue();

    Map<String, Object> docB = new LinkedHashMap<>(docA);
    docB.put("port", 9201);
    assertThat(
            service.sameSpec(
                new SeedOrderTestSpec(List.of(docA)), new SeedOrderTestSpec(List.of(docB))))
        .isFalse();

    assertThat(KailashMetaJson.mapper().writeValueAsString(a))
        .isEqualTo(KailashMetaJson.mapper().writeValueAsString(a));
  }

  @Test
  @DisplayName("快照绑定比对（F5）：null/null 过；同 id 过；换 snapshotId → 400 消息带键/槽/两个快照 id")
  void snapshotBindingComparison() {
    SlotSpec spec = new EngineTestSlotSpec("idx-1", null);

    Slot bare =
        service.dispatchIdempotentHit(
            "k", row(SlotStatus.ALLOCATED, Instant.now().plusSeconds(600), spec), spec, null);
    assertThat(bare.slotId()).isEqualTo("slot-hit-1");

    SlotEntity bound = row(SlotStatus.ALLOCATED, Instant.now().plusSeconds(600), spec);
    bound.setBoundSnapshotId("snap-1");
    assertThat(service.dispatchIdempotentHit("k", bound, spec, "snap-1").slotId())
        .isEqualTo("slot-hit-1");

    SlotEntity boundOther = row(SlotStatus.ALLOCATED, Instant.now().plusSeconds(600), spec);
    boundOther.setBoundSnapshotId("snap-1");
    assertThatThrownBy(() -> service.dispatchIdempotentHit("k", boundOther, spec, "snap-2"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("slot-hit-1")
        .hasMessageContaining("snap-1")
        .hasMessageContaining("snap-2")
        .hasMessageContaining("k")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);

    assertThatThrownBy(() -> service.dispatchIdempotentHit("k", boundOther, spec, null))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  @DisplayName("撞约束收窄：两条标记串命中；其它 DIVE（Data too long）不命中")
  void violationNarrowing() {
    assertThat(
            SlotService.isIdempotencyKeyViolation(
                new DataIntegrityViolationException(
                    "Duplicate entry 'x' for key 'ka_slot.uk_ka_slot_idempotency_key'")))
        .isTrue();
    assertThat(
            SlotService.isIdempotencyKeyViolation(
                new DataIntegrityViolationException(
                    "UNIQUE constraint failed: ka_slot.owner, ka_slot.category,"
                        + " ka_slot.idempotency_key")))
        .isTrue();
    assertThat(
            SlotService.isIdempotencyKeyViolation(
                new DataIntegrityViolationException(
                    "Data too long for column 'idempotency_key' at row 1")))
        .isFalse();
  }
}
