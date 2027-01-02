/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.plugin.redis.RedisConnection;
import com.wxcount.kailash.plugin.redis.RedisSpecModule;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SlotRequestAssemblerTest {

  private final SpecModuleRegistry specModules =
      new SpecModuleRegistry(List.of(new RedisSpecModule()));
  private final InstanceRepository instanceRepository = mock(InstanceRepository.class);
  private final CredentialGroupRepository credentialGroupRepository =
      mock(CredentialGroupRepository.class);
  private final SlotRequestAssembler assembler =
      new SlotRequestAssembler(specModules, instanceRepository, credentialGroupRepository);

  private static SlotEntity entityWithoutConnection(String slotId) {
    SlotEntity entity = new SlotEntity();
    entity.setSlotId(slotId);
    entity.setCategory("redis");
    entity.setResourceName("idx-" + slotId);
    entity.setStatus(SlotStatus.ALLOCATING);
    entity.setCreatedAt(Instant.parse("2026-09-20T00:00:00Z"));
    entity.setExpiresAt(Instant.parse("2026-09-20T01:00:00Z"));
    return entity;
  }

  @Test
  void pooledRequestsCarryCorrelationIdsAndLegacyOverloadsLeaveThemNull() {
    SlotEntity slot = entityWithoutConnection("pool-log");
    slot.setPoolResourceId("pool-log");
    slot.setPoolResourceGeneration(4L);

    ShellRequest shell =
        assembler.shellRequestOf(
            slot, PoolAction.REVOKE, 2L, null, null, null, "req-log", "op-log", "agent-log");
    SeedRequest seed = assembler.seedRequestOf(slot, 2L, "req-log", "op-log", "agent-log");

    assertThat(shell.requestId()).isEqualTo("req-log");
    assertThat(shell.operationId()).isEqualTo("op-log");
    assertThat(shell.agentId()).isEqualTo("agent-log");
    assertThat(seed.requestId()).isEqualTo("req-log");
    assertThat(seed.operationId()).isEqualTo("op-log");
    assertThat(seed.agentId()).isEqualTo("agent-log");
    assertThat(assembler.shellRequestOf(slot, PoolAction.REVOKE, 2L, null, null, null).requestId())
        .isNull();
    assertThat(assembler.seedRequestOf(slot, 2L).requestId()).isNull();
  }

  @Test
  @DisplayName("toSlot (acquire finalize exit): null-connection row fails fast with ISE")
  void toSlot_nullConnection_failsFast() {
    SlotEntity entity = entityWithoutConnection("kg-nocx-finalize");

    assertThatThrownBy(() -> assembler.toSlot(entity))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("kg-nocx-finalize")
        .hasMessageContaining("has no persisted connection");
  }

  @Test
  @DisplayName(
      "toSlot exit: bound-instance descriptor keeps lastProbedAt/lastProbeDetail/gauges null")
  void toSlot_instanceDescriptor_probeFieldsStayNull() {
    SlotEntity entity = entityWithoutConnection("kg-slot-exit");
    entity.setStatus(SlotStatus.PROVISIONED);
    entity.setConnection(new RedisConnection("redis", "127.0.0.1", 6379, 3, "kg_ab12cd34"));
    entity.setInstanceName("redis-1");
    InstanceEntity instance = new InstanceEntity();
    instance.setName("redis-1");
    instance.setCategory("redis");
    instance.setHealthy(true);
    instance.setCapacity(10);
    instance.setLastProbeAt(Instant.parse("2026-11-29T00:00:00Z"));
    instance.setLastProbeDetail("agent report: healthy=true");
    instance.setGauges(Map.of("connections", 42L));
    when(instanceRepository.findByCategoryAndName("redis", "redis-1"))
        .thenReturn(Optional.of(instance));

    Slot slot = assembler.toSlot(entity);

    assertThat(slot.instance()).isNotNull();
    assertThat(slot.urls()).isNotEmpty();
    assertThat(slot.instance().lastProbedAt()).isNull();
    assertThat(slot.instance().lastProbeDetail()).isNull();
    assertThat(slot.instance().gauges()).isNull();
  }

  @Test
  @DisplayName(
      "toSlotForProbe (probe exit): null-connection row still assembles (transitional read"
          + " allowed)")
  void toSlotForProbe_nullConnection_stillAssembles() {
    SlotEntity entity = entityWithoutConnection("kg-nocx-probe");

    Slot slot = assembler.toSlotForProbe(entity);

    assertThat(slot.slotId()).isEqualTo("kg-nocx-probe");
    assertThat(slot.connection()).isNull();
    assertThat(slot.urls()).isEmpty();
    assertThat(slot.status()).isEqualTo(SlotStatus.ALLOCATING);
    assertThat(slot.instance()).isNull();
  }

  @Test
  @DisplayName(
      "toSlotForProbe: connection passes through and urls stay empty (probe SPI reads none of"
          + " them)")
  void toSlotForProbe_connectionPassthrough_urlsEmpty() {
    SlotEntity entity = entityWithoutConnection("kg-probe-cx");
    entity.setStatus(SlotStatus.PROVISIONED);
    entity.setConnection(new RedisConnection("redis", "127.0.0.1", 6379, 3, "kg_ab12cd34"));

    Slot slot = assembler.toSlotForProbe(entity);

    assertThat(slot.connection())
        .isEqualTo(new RedisConnection("redis", "127.0.0.1", 6379, 3, "kg_ab12cd34"));
    assertThat(slot.urls()).isEmpty();
  }

  @Test
  void ordinaryShellRequestOmitsAllPoolFieldsEvenForPooledSlot() {
    SlotEntity entity = pooledRedisEntity();

    ShellRequest request = assembler.shellRequestOf(entity);

    assertThat(request.slotId()).isEqualTo(entity.getSlotId());
    assertThat(request.poolAction()).isNull();
    assertThat(request.poolResourceId()).isNull();
    assertThat(request.poolGeneration()).isNull();
    assertThat(request.poolAttempt()).isNull();
    assertThat(request.poolNextSchema()).isNull();
    assertThat(request.poolNextRole()).isNull();
    assertThat(request.poolNextPassword()).isNull();
  }

  @Test
  void pooledShellRequestCarriesActionAttemptAndRecycleIdentity() {
    SlotEntity entity = pooledRedisEntity();

    ShellRequest request =
        assembler.shellRequestOf(
            entity, PoolAction.RECYCLE, 3L, "kp_next", "kp_role", "next-secret");

    assertThat(request.slotId()).isEqualTo("pool-resource");
    assertThat(request.poolAction()).isEqualTo(PoolAction.RECYCLE);
    assertThat(request.poolResourceId()).isEqualTo("pool-resource");
    assertThat(request.poolGeneration()).isEqualTo(4L);
    assertThat(request.poolAttempt()).isEqualTo(3L);
    assertThat(request.poolNextSchema()).isEqualTo("kp_next");
    assertThat(request.poolNextRole()).isEqualTo("kp_role");
    assertThat(request.poolNextPassword()).isEqualTo("next-secret");
  }

  @Test
  void pooledRevokeAndDiscardRejectNextGenerationFields() {
    SlotEntity entity = pooledRedisEntity();
    for (PoolAction action : List.of(PoolAction.REVOKE, PoolAction.DISCARD)) {
      ShellRequest request = assembler.shellRequestOf(entity, action, 3L, null, null, null);
      assertThat(request.poolAction()).isEqualTo(action);
      assertThat(request.poolNextSchema()).isNull();
      assertThatThrownBy(
              () -> assembler.shellRequestOf(entity, action, 3L, "kp_next", "kp_role", "secret"))
          .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
          .hasMessageContaining("must not carry next-generation fields");
    }
  }

  @Test
  void pooledShellRequestRejectsIncompleteAssembly() {
    SlotEntity ordinary = redisEntity("ordinary");
    assertThatThrownBy(
            () -> assembler.shellRequestOf(ordinary, PoolAction.REVOKE, 1L, null, null, null))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("no pool resource identity");
    assertThatThrownBy(
            () ->
                assembler.shellRequestOf(
                    pooledRedisEntity(), PoolAction.RECYCLE, 1L, null, null, null))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("complete next-generation identity");
  }

  @Test
  void seedRequestsUseExplicitPooledOverload() {
    SlotEntity entity = pooledRedisEntity();
    SeedRequest ordinary = assembler.seedRequestOf(entity);
    assertThat(ordinary.slotId()).isEqualTo(entity.getSlotId());
    assertThat(ordinary.poolResourceId()).isNull();
    assertThat(ordinary.poolGeneration()).isNull();
    assertThat(ordinary.poolAttempt()).isNull();

    SeedRequest pooled = assembler.seedRequestOf(entity, 5L);
    assertThat(pooled.slotId()).isEqualTo("pool-resource");
    assertThat(pooled.poolResourceId()).isEqualTo("pool-resource");
    assertThat(pooled.poolGeneration()).isEqualTo(4L);
    assertThat(pooled.poolAttempt()).isEqualTo(5L);
  }

  @Test
  void pooledInlineSeedCarriesWriteBackIdentityAndCorrelationIds() {
    SlotEntity slot = pooledRedisEntity();
    slot.setConnection(new RedisConnection("redis", "127.0.0.1", 6379, 3, "kg_ab12cd34"));
    var instance =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "redis-1", "redis", null, null, null, null, null);
    var out =
        new com.wxcount.kailash.sdk.driver.AcquireResult(
            new SlotCredentials("slot-user", "pw", null),
            "final-resource",
            slot.getConnection(),
            "write-back-resource",
            9L,
            6L);

    SeedRequest legacy = assembler.seedRequestOf(slot, out, instance, 6L);
    assertThat(legacy.slotId()).isEqualTo("write-back-resource");
    assertThat(legacy.resourceName()).isEqualTo("final-resource");
    assertThat(legacy.slotCredentials()).isEqualTo(out.credentials());
    assertThat(legacy.connection()).isEqualTo(out.connection());
    assertThat(legacy.instance()).isSameAs(instance);
    assertThat(legacy.poolResourceId()).isEqualTo("write-back-resource");
    assertThat(legacy.poolGeneration()).isEqualTo(9L);
    assertThat(legacy.poolAttempt()).isEqualTo(6L);
    assertThat(legacy.requestId()).isNull();
    assertThat(legacy.operationId()).isNull();
    assertThat(legacy.agentId()).isNull();

    SeedRequest correlated =
        assembler.seedRequestOf(slot, out, instance, 6L, "req-inline", "op-inline", "agent-inline");
    assertThat(correlated.requestId()).isEqualTo("req-inline");
    assertThat(correlated.operationId()).isEqualTo("op-inline");
    assertThat(correlated.agentId()).isEqualTo("agent-inline");
  }

  @Test
  void pooledInlineSeedRejectsMissingIdentityAndNonPositiveAttempt() {
    SlotEntity slot = pooledRedisEntity();
    var instance =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "redis-1", "redis", null, null, null, null, null);
    var valid =
        new com.wxcount.kailash.sdk.driver.AcquireResult(
            null, "final-resource", null, "resource", 9L, 6L);
    for (var invalid :
        List.of(
            new com.wxcount.kailash.sdk.driver.AcquireResult(
                null, "final-resource", null, null, 9L, 6L),
            new com.wxcount.kailash.sdk.driver.AcquireResult(
                null, "final-resource", null, "resource", null, 6L))) {
      assertThatThrownBy(() -> assembler.seedRequestOf(slot, invalid, instance, 6L))
          .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
          .hasMessageContaining("pooled inline seed requires write-back identity and poolAttempt");
    }
    for (Long attempt : new Long[] {null, 0L, -1L}) {
      assertThatThrownBy(() -> assembler.seedRequestOf(slot, valid, instance, attempt))
          .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
          .hasMessageContaining("pooled inline seed requires write-back identity and poolAttempt");
    }
  }

  @Test
  void pooledRequestsRejectMissingGenerationAndNonPositiveAttempt() {
    SlotEntity missingGeneration = pooledRedisEntity();
    missingGeneration.setPoolResourceGeneration(null);
    assertThatThrownBy(() -> assembler.seedRequestOf(missingGeneration, 1L))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("pooled seed requires resource identity");
    assertThatThrownBy(
            () ->
                assembler.shellRequestOf(
                    missingGeneration, PoolAction.REVOKE, 1L, null, null, null))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("no pool resource identity");
    SlotEntity slot = pooledRedisEntity();
    for (Long attempt : new Long[] {null, 0L, -1L}) {
      assertThatThrownBy(() -> assembler.seedRequestOf(slot, attempt))
          .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
          .hasMessageContaining("pooled seed requires resource identity");
      assertThatThrownBy(
              () -> assembler.shellRequestOf(slot, PoolAction.REVOKE, attempt, null, null, null))
          .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
          .hasMessageContaining("poolAction and a positive poolAttempt are required");
    }
    assertThatThrownBy(() -> assembler.shellRequestOf(slot, null, 1L, null, null, null))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("poolAction and a positive poolAttempt are required");
  }

  @Test
  void poolAttemptOneIsAcceptedByShellSeedAndInlineSeed() {
    SlotEntity slot = pooledRedisEntity();
    ShellRequest shell = assembler.shellRequestOf(slot, PoolAction.REVOKE, 1L, null, null, null);
    SeedRequest seed = assembler.seedRequestOf(slot, 1L);
    var instance =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "redis-1", "redis", null, null, null, null, null);
    var out =
        new com.wxcount.kailash.sdk.driver.AcquireResult(
            null, "final-resource", null, "resource", 1L, 1L);
    SeedRequest inline = assembler.seedRequestOf(slot, out, instance, 1L);
    assertThat(shell.poolAttempt()).isEqualTo(1L);
    assertThat(seed.poolAttempt()).isEqualTo(1L);
    assertThat(inline.poolAttempt()).isEqualTo(1L);
  }

  private static SlotEntity pooledRedisEntity() {
    SlotEntity entity = redisEntity("slot-pooled");
    entity.setPoolResourceId("pool-resource");
    entity.setPoolResourceGeneration(4L);
    return entity;
  }

  @Test
  @DisplayName("shellRequestOf: instanceName 缺失的行 → 路由最小句柄照常装配（agent 侧补齐全量句柄；引擎不查实例目录）")
  void shellRequestOf_instancelessRowStillAssembles() {
    SlotEntity entity = entityWithoutConnection("kg-orphan");
    entity.setCategory("redis");
    entity.setInstanceName("ghost-inst");
    entity.setSpec(new com.wxcount.kailash.plugin.redis.RedisSlotSpec(null));

    ShellRequest req = assembler.shellRequestOf(entity);
    assertThat(req.slotId()).isEqualTo(entity.getSlotId());
    assertThat(req.instance().name()).isEqualTo("ghost-inst");
    assertThat(req.instance().category()).isEqualTo("redis");
    assertThat(req.tenantId()).isNull();
  }

  @Test
  @DisplayName("shellRequestOf: 行内已有 slotUsername 时保留行值并透传 credentialGroupId")
  void shellRequestOf_existingUsernameWinsAndGroupIdPassesThrough() {
    SlotEntity entity = redisEntity("kg-existing-user");
    entity.setCredentialGroupId(41L);
    entity.setCredentials(new SlotCredentials("slot-user", "pw", null));

    ShellRequest req = assembler.shellRequestOf(entity);

    assertThat(req.slotUsername()).isEqualTo("slot-user");
    assertThat(req.credentialGroupId()).isEqualTo(41L);
    verifyNoInteractions(credentialGroupRepository);
  }

  @Test
  @DisplayName("shellRequestOf: slotUsername 为空且 credentialGroupId 非空时取组行 username")
  void shellRequestOf_missingUsernameFallsBackToGroupRow() {
    SlotEntity entity = redisEntity("kg-group-user");
    entity.setCredentialGroupId(42L);
    CredentialGroupEntity group = new CredentialGroupEntity();
    group.setId(42L);
    group.setUsername("group-user");
    when(credentialGroupRepository.findById(42L)).thenReturn(Optional.of(group));

    ShellRequest req = assembler.shellRequestOf(entity);

    assertThat(req.slotUsername()).isEqualTo("group-user");
    assertThat(req.credentialGroupId()).isEqualTo(42L);
  }

  @Test
  @DisplayName("shellRequestOf: slotUsername 为空白时同样取组行 username")
  void shellRequestOf_blankUsernameFallsBackToGroupRow() {
    SlotEntity entity = redisEntity("kg-blank-user");
    entity.setCredentialGroupId(43L);
    entity.setCredentials(new SlotCredentials("  ", "pw", null));
    CredentialGroupEntity group = new CredentialGroupEntity();
    group.setId(43L);
    group.setUsername("group-user");
    when(credentialGroupRepository.findById(43L)).thenReturn(Optional.of(group));

    ShellRequest req = assembler.shellRequestOf(entity);

    assertThat(req.slotUsername()).isEqualTo("group-user");
  }

  @Test
  @DisplayName("shellRequestOf: 组行缺失时 fail-fast，不静默回落空用户名")
  void shellRequestOf_missingGroupRowFailsFast() {
    SlotEntity entity = redisEntity("kg-missing-group");
    entity.setCredentialGroupId(44L);

    assertThatThrownBy(() -> assembler.shellRequestOf(entity))
        .isInstanceOf(com.wxcount.common.exception.NotFoundException.class)
        .hasMessageContaining("credential group 44 not found");
  }

  @Test
  @DisplayName("shellRequestOf: 派生组 credentialGroupId 为 null 时不查组行")
  void shellRequestOf_derivedGroupDoesNotReadGroupRow() {
    SlotEntity entity = redisEntity("kg-derived");

    ShellRequest req = assembler.shellRequestOf(entity);

    assertThat(req.slotUsername()).isNull();
    assertThat(req.credentialGroupId()).isNull();
    verifyNoInteractions(credentialGroupRepository);
  }

  private static SlotEntity redisEntity(String slotId) {
    SlotEntity entity = entityWithoutConnection(slotId);
    entity.setCategory("redis");
    entity.setInstanceName("redis-1");
    entity.setSpec(new com.wxcount.kailash.plugin.redis.RedisSlotSpec(null));
    return entity;
  }

  @Test
  @DisplayName("shellRequestOf / seedRequestOf: 透传 slot 行 tenantId（租户槽非空、平台槽 null）")
  void shellAndSeedRequest_carryTenantIdFromSlotEntity() {
    SlotEntity entity = entityWithoutConnection("kg-tenant-a");
    entity.setCategory("redis");
    entity.setInstanceName("redis-1");
    entity.setTenantId("tenant-a");
    entity.setSpec(new com.wxcount.kailash.plugin.redis.RedisSlotSpec(null));
    entity.setConnection(new RedisConnection("redis", "127.0.0.1", 6379, 0, "kg_11223344"));

    ShellRequest shellReq = assembler.shellRequestOf(entity);
    com.wxcount.kailash.sdk.dto.SeedRequest seedReq = assembler.seedRequestOf(entity);
    com.wxcount.kailash.sdk.dto.SeedRequest inlineSeedReq =
        assembler.seedRequestOf(
            entity,
            new com.wxcount.kailash.sdk.driver.AcquireResult(null, "res-1", entity.getConnection()),
            shellReq.instance());

    assertThat(shellReq.tenantId()).isEqualTo("tenant-a");
    assertThat(seedReq.tenantId()).isEqualTo("tenant-a");
    assertThat(inlineSeedReq.tenantId()).isEqualTo("tenant-a");
  }
}
