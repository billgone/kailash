/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.UnprocessableEntityException;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.kailash.engine.agent.dispatch.RemoteAgentDispatcher;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotSeedLimitPathTest {

  private static final String CATEGORY = "engine-test";

  static class LargeSeed extends EngineTestSeedSpec {
    private final String sql;

    LargeSeed(String sql) {
      super(false);
      this.sql = sql;
    }

    @JsonProperty("sql")
    public String sql() {
      return sql;
    }
  }

  private SlotService service;
  private SlotRepository slots;
  private SlotDriver driver;
  private SlotDriverResolver resolver;
  private InstanceService instances;
  private SeedLimitProperties properties;
  private SeedLimitValidator validator;
  private SpecModuleRegistry modules;

  @BeforeEach
  void setUp() {
    slots = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    resolver = mock(SlotDriverResolver.class);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(driver);
    instances = mock(InstanceService.class);
    when(instances.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "seed-limit-instance"));
    when(instances.findInstance(CATEGORY, "seed-limit-instance"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "seed-limit-instance")));
    properties = new SeedLimitProperties();
    properties.setMaxBytes(1);
    validator =
        spy(
            new SeedLimitValidator(
                properties,
                JsonMapper.builder()
                    .registerSubtypes(
                        EngineTestSlotSpec.class,
                        EngineTestSeedSpec.class,
                        LargeSeed.class,
                        EngineTestConnection.class)
                    .build(),
                JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES));
    modules = new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
    service =
        new SlotService(
            modules,
            slots,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment()
                    .withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            mock(CredentialGroupRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            mock(org.springframework.beans.factory.ObjectProvider.class),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            resolver,
            validator);
  }

  @Test
  void acquireRejectsBeforePlacementAndDriver() {
    AcquireRequest request =
        new AcquireRequest(new EngineTestSlotSpec(CATEGORY, new EngineTestSeedSpec(false)));
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    request, "owner", null, new PlacementIdentity(null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=")
        .hasMessageContaining("limit=1")
        .hasMessageNotContaining("empty");
    verify(instances, never()).selectAndLock(any(), any(), any(), any(), any());
    verify(driver, never()).acquire(any());
  }

  @Test
  void provisionRejectsBeforeTransitionAndDriver() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("seed-limit-slot");
    slot.setCategory(CATEGORY);
    slot.setStatus(SlotStatus.ALLOCATED);
    slots.save(slot);
    ProvisionRequest request = new ProvisionRequest(new EngineTestSeedSpec(false));

    assertThatThrownBy(() -> service.claimProvisioning(slot, request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=")
        .hasMessageContaining("limit=1");
    assertThat(slots.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
    verify(driver, never()).provision(any(), any());
  }

  @Test
  void remoteAcquireRejectsOversizedWireBeforeSave() {
    properties.setMaxBytes(64L * 1024 * 1024);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(mock(RemoteAgentDispatcher.class));
    EngineTestSlotSpec spec =
        new EngineTestSlotSpec(CATEGORY, new LargeSeed("x".repeat(9 * 1024 * 1024)));
    spec.setCallerApp("test");
    spec.setCallerRun("run");
    spec.setTimeoutSeconds(300);

    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec), "owner", null, new PlacementIdentity(null, null)))
        .isInstanceOf(UnprocessableEntityException.class);
    assertThat(slots.findAll()).isEmpty();
  }

  @Test
  void remoteProvisionRejectsOversizedWireBeforeTransition() {
    properties.setMaxBytes(64L * 1024 * 1024);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(mock(RemoteAgentDispatcher.class));
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("remote-large-seed-slot");
    slot.setCategory(CATEGORY);
    slot.setStatus(SlotStatus.ALLOCATED);
    slots.save(slot);

    assertThatThrownBy(
            () ->
                service.claimProvisioning(
                    slot, new ProvisionRequest(new LargeSeed("x".repeat(9 * 1024 * 1024)))))
        .isInstanceOf(UnprocessableEntityException.class);
    assertThat(slots.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  void remoteAcquireRunsWireCapacityCheckBeforeSave() {
    properties.setMaxBytes(64L * 1024 * 1024);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(mock(RemoteAgentDispatcher.class));
    EngineTestSlotSpec spec = new EngineTestSlotSpec(CATEGORY, new EngineTestSeedSpec(false));
    spec.setCallerApp("test");
    spec.setCallerRun("run");
    spec.setTimeoutSeconds(300);
    AcquireRequest request = new AcquireRequest(spec);

    service.assembleAndPersistAllocating(request, "owner", null, new PlacementIdentity(null, null));

    assertThat(slots.findAll()).hasSize(1);
    verify(resolver).resolve(any(SlotEntity.class));
    verify(validator).validateAgentWire(spec, modules.byCategory(CATEGORY).orElseThrow(), false);
  }

  @Test
  void remoteSnapshotAcquireRunsSnapshotWireCapacityCheck() {
    properties.setMaxBytes(64L * 1024 * 1024);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(mock(RemoteAgentDispatcher.class));
    EngineTestSlotSpec spec = new EngineTestSlotSpec(CATEGORY, new EngineTestSeedSpec(false));
    spec.setCallerApp("test");
    spec.setCallerRun("run");
    spec.setTimeoutSeconds(300);

    service.assembleAndPersistAllocating(
        new AcquireRequest(spec),
        "owner",
        new InstanceService.SnapshotAffinity("source-instance", "agent-source"),
        new PlacementIdentity(null, null));

    assertThat(slots.findAll()).hasSize(1);
    verify(resolver).resolve(any(SlotEntity.class));
    verify(validator).validateAgentWire(spec, modules.byCategory(CATEGORY).orElseThrow(), true);
  }

  @Test
  void remoteProvisionRunsWireCapacityCheckBeforeTransition() {
    properties.setMaxBytes(64L * 1024 * 1024);
    when(resolver.resolve(any(SlotEntity.class))).thenReturn(mock(RemoteAgentDispatcher.class));
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("remote-seed-slot");
    slot.setCategory(CATEGORY);
    slot.setStatus(SlotStatus.ALLOCATED);
    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);
    slot.setSpec(new EngineTestSlotSpec(CATEGORY, seed));
    slots.save(slot);

    service.claimProvisioning(slot, new ProvisionRequest(seed));

    assertThat(slots.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONING);
    verify(resolver).resolve(slot);
    verify(validator)
        .validateProvisionAgentWire(seed, slot, modules.byCategory(CATEGORY).orElseThrow());
  }

  @Test
  void embeddedAcquireSkipsWireCapacityCheckForOversizedSeed() {
    properties.setMaxBytes(64L * 1024 * 1024);

    EngineTestSlotSpec spec =
        new EngineTestSlotSpec(CATEGORY, new LargeSeed("x".repeat(9 * 1024 * 1024)));
    spec.setCallerApp("test");
    spec.setCallerRun("run");
    spec.setTimeoutSeconds(300);

    service.assembleAndPersistAllocating(
        new AcquireRequest(spec), "owner", null, new PlacementIdentity(null, null));

    assertThat(slots.findAll()).hasSize(1);
    verify(validator, never()).validateAgentWire(any(SlotSpec.class), any(), anyBoolean());
  }

  @Test
  void embeddedProvisionSkipsWireCapacityCheckForOversizedSeed() {
    properties.setMaxBytes(64L * 1024 * 1024);
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("embedded-large-seed-slot");
    slot.setCategory(CATEGORY);
    slot.setStatus(SlotStatus.ALLOCATED);
    slots.save(slot);

    service.claimProvisioning(
        slot, new ProvisionRequest(new LargeSeed("x".repeat(9 * 1024 * 1024))));

    assertThat(slots.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONING);
    verify(validator, never()).validateProvisionAgentWire(any(), any(), any());
  }
}
