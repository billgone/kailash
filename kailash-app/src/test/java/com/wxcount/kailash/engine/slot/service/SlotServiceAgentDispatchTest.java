/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSeedPayload;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotServiceAgentDispatchTest {

  private static final String CATEGORY = "engine-test";
  private static final String INSTANCE_NAME = "agent-pg-1";
  private static final String AGENT_ID = "agent-1";

  private SlotRepository slotStore;
  private SnapshotRepository snapshotStore;
  private SnapshotStore payloadStore;
  private SlotDriver driver;
  private InstanceService instanceService;
  private AgentOperationService agentOperationService;
  private SnapshotQuotaGuard quotaGuard;
  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder()
            .registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class)
            .build());
  }

  @AfterEach
  void tearDownAuth() {
    AuthContext.clear();
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("u2", "it-runner", UserRole.USER);
    slotStore = LoopbackRepositories.slotRepository();
    snapshotStore = LoopbackRepositories.snapshotRepository();
    payloadStore = mock(SnapshotStore.class);
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    instanceService = mock(InstanceService.class);
    agentOperationService = mock(AgentOperationService.class);

    when(agentOperationService.snapshotSizeBytes(anyString(), anyString())).thenReturn(null);
    quotaGuard = mock(SnapshotQuotaGuard.class);
    service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.of(payloadStore),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            mock(CredentialGroupRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            agentOperationService,
            mock(AgentRepository.class),
            fixedProvider(null),
            quotaGuard,
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
  }

  private static CategoryEnablement enabledEnablement() {
    return new CategoryEnablement(
        new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
        LoopbackRepositories.categoryEnablementRepository());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }

  private SlotEntity boundSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-agent-1");
    slot.setCategory(CATEGORY);
    slot.setOwner("u2");
    slot.setResourceName("idx-agent");
    slot.setSpec(new EngineTestSlotSpec("idx-agent", null));
    slot.setCredentials(new SlotCredentials("slot-u", "slot-p", null));
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setInstanceName(INSTANCE_NAME);
    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plusSeconds(3600));
    slotStore.save(slot);
    return slot;
  }

  private void stubAgentOrigin() {
    when(instanceService.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AGENT_ID)));
    stubBoundInstanceView();
  }

  private void stubBoundInstanceView() {
    InstanceEntity row = new InstanceEntity();
    row.setCategory(CATEGORY);
    row.setName(INSTANCE_NAME);
    row.setEndpoint("http://agent-pg-1:15432/kailash");
    row.setCapacity(10);
    when(instanceService.findInstance(CATEGORY, INSTANCE_NAME)).thenReturn(Optional.of(row));
  }

  @Test
  @DisplayName("driverAcquire: resolved driver invoked, result written back to entity")
  void driverAcquire_dispatchesToResolvedDriverAndWritesBack() {
    stubBoundInstanceView();
    SlotEntity slot = boundSlot();
    when(driver.acquire(any(ShellRequest.class)))
        .thenReturn(
            new AcquireResult(
                new SlotCredentials("slot-u", "slot-p", null),
                "agent-renamed",
                new EngineTestConnection()));

    AcquireResult out = service.driverAcquire(slot, null);

    assertThat(out.resourceName()).isEqualTo("agent-renamed");

    assertThat(slot.getResourceName()).isEqualTo("agent-renamed");
    assertThat(slot.getConnection())
        .as("the acquired connection is the driver write-back, final as-is")
        .isInstanceOf(EngineTestConnection.class);

    ArgumentCaptor<ShellRequest> shell = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).acquire(shell.capture());
    assertThat(shell.getValue().resourceName()).isEqualTo("idx-agent");
    assertThat(shell.getValue().slotUsername()).isEqualTo("slot-u");
    assertThat(shell.getValue().spec()).isNotNull();
    assertThat(shell.getValue().instance().name()).isEqualTo(INSTANCE_NAME);
    assertThat(shell.getValue().instance().category()).isEqualTo(CATEGORY);
    assertThat(shell.getValue().instance().adminCredentials())
        .as(
            "the routing handle carries no credentials (engine no longer reads ka_instance secrets)")
        .isNull();
  }

  @Test
  @DisplayName("driverAcquire: acquire only, no inline provision")
  void driverAcquire_acquireOnly_noProvision() {
    stubBoundInstanceView();
    SlotEntity slot = boundSlot();
    slot.setSpec(new EngineTestSlotSpec("idx-agent", new EngineTestSeedSpec(false)));
    when(driver.performsInlineSeedProvision()).thenReturn(false);
    when(driver.acquire(any(ShellRequest.class)))
        .thenReturn(
            new AcquireResult(
                new SlotCredentials("real-slot-u", "real-slot-p", null),
                "kg_12345678_real",
                new EngineTestConnection()));

    AcquireResult out = service.driverAcquire(slot, null);

    assertThat(out.resourceName()).isEqualTo("kg_12345678_real");
    assertThat(slot.getResourceName()).isEqualTo("kg_12345678_real");
    assertThat(slot.getCredentials().username()).isEqualTo("real-slot-u");
    assertThat(slot.getConnection()).isInstanceOf(EngineTestConnection.class);

    verify(driver, never()).provision( any(SeedRequest.class), any());

  }

  @Test
  @DisplayName(
      "driverProvisionAfterAcquire(slot, out): seeds with the real acquired resource identity")
  void driverProvision_afterAcquire_seedsWithRealResourceIdentity() {
    stubBoundInstanceView();
    SlotEntity slot = boundSlot();
    slot.setSpec(new EngineTestSlotSpec("idx-agent", new EngineTestSeedSpec(false)));
    when(driver.performsInlineSeedProvision()).thenReturn(false);
    AcquireResult out =
        new AcquireResult(
            new SlotCredentials("real-slot-u", "real-slot-p", null),
            "kg_12345678_real",
            new EngineTestConnection());
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());
    slot.setConnection(out.connection());

    service.driverProvisionAfterAcquire(slot, out);

    ArgumentCaptor<SeedRequest> seed = ArgumentCaptor.forClass(SeedRequest.class);
    verify(driver).provision(seed.capture(), any());
    assertThat(seed.getValue().resourceName()).isEqualTo("kg_12345678_real");
    assertThat(seed.getValue().slotCredentials().username()).isEqualTo("real-slot-u");
    assertThat(seed.getValue().connection()).isInstanceOf(EngineTestConnection.class);
  }

  @Test
  @DisplayName("driverProvisionAfterAcquire(slot, out): inline-seeding driver skipped")
  void driverProvision_afterAcquire_inlineSeedingDriverSkipped() {
    stubBoundInstanceView();
    SlotEntity slot = boundSlot();
    slot.setSpec(new EngineTestSlotSpec("idx-agent", new EngineTestSeedSpec(false)));
    when(driver.performsInlineSeedProvision()).thenReturn(true);

    service.driverProvisionAfterAcquire(slot, new AcquireResult(null, "agent-renamed"));

    verify(driver, never()).provision( any(SeedRequest.class), any());

  }

  @Test
  @DisplayName("driverProvisionAfterAcquire(slot, out): empty seed no-op")
  void driverProvision_afterAcquire_emptySeedNoop() {
    stubBoundInstanceView();
    SlotEntity slot = boundSlot();
    when(driver.performsInlineSeedProvision()).thenReturn(false);

    service.driverProvisionAfterAcquire(slot, new AcquireResult(null, "agent-renamed"));

    verify(driver, never()).provision( any(SeedRequest.class), any());

  }

  @Test
  @DisplayName("driverProvision null seed: no driver call (no-op)")
  void driverProvision_nullSeed_noDispatch() {
    service.driverProvision(boundSlot(), null);

    verify(driver, never()).provision( any(SeedRequest.class), any());

  }

  @Test
  @DisplayName("driverRestore: same two-step order on the resolved driver")
  void driverRestore_dispatchesSameTwoSteps() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);

    service.driverRestore(slot, "snap-ref-7");

    verify(driver).restoreSameNamespace(any(ShellRequest.class), eq("snap-ref-7"));
    verify(driver).restoreSameNamespace(any(SeedRequest.class), eq("snap-ref-7"));
  }

  private SlotEntity allocatingPlaceholderSlot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(CATEGORY);
    slot.setOwner("u2");
    slot.setResourceName("idx-pending-" + slotId);
    slot.setSpec(new EngineTestSlotSpec("idx-pending-" + slotId, null));
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setInstanceName(INSTANCE_NAME);
    slot.setCreatedAt(Instant.now());
    slot.setStateChangedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plusSeconds(3600));
    slotStore.save(slot);
    return slot;
  }

  @Test
  @DisplayName(
      "driverDeprovision ALLOCATING: journal SUCCEEDED ACQUIRE overrides the placeholder row")
  void driverDeprovision_allocating_withSucceededAcquireJournal_usesRealWriteBack() {
    stubBoundInstanceView();
    SlotEntity slot = allocatingPlaceholderSlot("slot-alloc-journal");
    AcquireResult journal =
        new AcquireResult(
            new SlotCredentials("kg_journal_role", "journal-pw", null),
            "kg_12345678_real",
            new EngineTestConnection());
    when(agentOperationService.latestSucceededAcquireResult(slot.getSlotId()))
        .thenReturn(Optional.of(journal));

    service.driverDeprovision(slot);

    ArgumentCaptor<ShellRequest> shell = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(shell.capture());
    assertThat(shell.getValue().resourceName()).isEqualTo("kg_12345678_real");
    assertThat(shell.getValue().slotUsername()).isEqualTo("kg_journal_role");
    assertThat(slot.getResourceName()).isEqualTo("kg_12345678_real");
    assertThat(slot.getCredentials().username()).isEqualTo("kg_journal_role");
    assertThat(slot.getConnection()).isInstanceOf(EngineTestConnection.class);
  }

  @Test
  @DisplayName("driverDeprovision ALLOCATING: FAILED acquireRecovery overrides the placeholder row")
  void driverDeprovision_allocating_withFailedAcquireRecovery_usesRealWriteBack() {
    stubBoundInstanceView();
    SlotEntity slot = allocatingPlaceholderSlot("slot-alloc-failed-journal");
    AcquireResult recovery =
        new AcquireResult(
            new SlotCredentials("kg_failed_role", "failed-pw", null), "kg_12345678_failed", null);
    when(agentOperationService.latestSucceededAcquireResult(slot.getSlotId()))
        .thenReturn(Optional.empty());
    when(agentOperationService.latestFailedAcquireRecovery(slot.getSlotId()))
        .thenReturn(Optional.of(recovery));

    service.driverDeprovision(slot);

    ArgumentCaptor<ShellRequest> shell = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(shell.capture());
    assertThat(shell.getValue().resourceName()).isEqualTo("kg_12345678_failed");
    assertThat(shell.getValue().slotUsername()).isEqualTo("kg_failed_role");
    assertThat(slot.getResourceName()).isEqualTo("kg_12345678_failed");
    assertThat(slot.getCredentials().username()).isEqualTo("kg_failed_role");
  }

  @Test
  @DisplayName("driverDeprovision ALLOCATING without SUCCEEDED ACQUIRE journal: row values kept")
  void driverDeprovision_allocating_withoutSucceededAcquireJournal_keepsRowValues() {
    stubBoundInstanceView();
    SlotEntity slot = allocatingPlaceholderSlot("slot-alloc-nojournal");
    slot.setCredentials(new SlotCredentials("row-user", "row-pw", null));
    when(agentOperationService.latestSucceededAcquireResult(slot.getSlotId()))
        .thenReturn(Optional.empty());
    when(agentOperationService.latestFailedAcquireRecovery(slot.getSlotId()))
        .thenReturn(Optional.empty());

    service.driverDeprovision(slot);

    ArgumentCaptor<ShellRequest> shell = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(shell.capture());
    assertThat(shell.getValue().resourceName()).isEqualTo("idx-pending-slot-alloc-nojournal");
    assertThat(shell.getValue().slotUsername()).isEqualTo("row-user");
    assertThat(slot.getConnection()).as("无 journal 写回可覆盖，connection 保持行值").isNull();
    verify(agentOperationService).latestFailedAcquireRecovery(slot.getSlotId());
  }

  @Test
  @DisplayName("driverDeprovision non-ALLOCATING: acquire journal not consulted")
  void driverDeprovision_nonAllocating_doesNotConsultAcquireJournal() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);

    service.driverDeprovision(slot);

    verify(agentOperationService, never()).latestSucceededAcquireResult(anyString());
    verify(agentOperationService, never()).latestFailedAcquireRecovery(anyString());
    verify(driver).deprovision(argThat(req -> "idx-agent".equals(req.resourceName())));
  }

  @Test
  @DisplayName("instanceless slot: all legs reach the in-process driver through the resolver")
  void instancelessLegsReachInProcessDriver() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);
    when(driver.snapshot(any(ShellRequest.class))).thenReturn("local-ref-1");

    service.driverDeprovision(slot);
    verify(driver)
        .deprovision(
            argThat(
                req ->
                    req != null
                        && req.spec() != null
                        && "slot-u".equals(req.slotUsername())
                        && "idx-agent".equals(req.resourceName())));

    SlotService.SnapshotOutcome outcome = service.driverSnapshot(slot);
    assertThat(outcome.ref()).isEqualTo("local-ref-1");
    assertThat(outcome.sizeBytes())
        .as("no journal row for an in-process path -> null (finalize falls back to store.size)")
        .isNull();

    service.driverProvision(slot, new EngineTestSeedSpec(false));
    verify(driver)
        .provision(any(SeedRequest.class), argThat(p -> p instanceof EngineTestSeedPayload));
  }

  @Test
  @DisplayName("driverDeprovision null spec: empty ShellSpec (non-null) reaches driver")
  void driverDeprovision_nullSpec_emptyShellSpecNotNull() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);
    slot.setSpec(null);

    service.driverDeprovision(slot);

    verify(driver).deprovision(argThat(req -> req != null && req.spec() != null));
  }

  @Test
  @DisplayName("agentIdOf: bound instance row -> agentId; instanceless -> null")
  void agentIdOf_resolvesByOrigin() {
    stubAgentOrigin();
    assertThat(service.agentIdOf(boundSlot())).isEqualTo(AGENT_ID);

    SlotEntity instanceless = boundSlot();
    instanceless.setInstanceName(null);
    assertThat(service.agentIdOf(instanceless)).isNull();
  }

  @Test
  @DisplayName(
      "claimSnapshotting: quota guard invoked, baseline autoDelete + sourceInstanceName persisted")
  void claimSnapshotting_recordsQuotaAndProvenance() {
    SlotEntity slot = boundSlot();
    slot.setStatus(SlotStatus.PROVISIONED);
    when(slotStore.claimTransition(anyString(), any(), any(), any(Instant.class))).thenReturn(1);

    SnapshotEntity snap = service.claimSnapshotting(slot, true);

    verify(quotaGuard).checkQuotaOnCreate("u2");
    assertThat(snap.isAutoDeleteOnRelease())
        .as("the baseline-snapshot opt-in flag lands in the row")
        .isTrue();
    assertThat(snap.getSourceInstanceName())
        .as("the source instance name lands in the row")
        .isEqualTo(INSTANCE_NAME);
    assertThat(snap.getOwner()).isEqualTo("u2");
    assertThat(snap.getCategory()).isEqualTo(CATEGORY);
    assertThat(snap.getSlotId()).isEqualTo("slot-agent-1");
  }

  @Test
  @DisplayName(
      "finalizeSnapshot bound slot: snapshotRef + agentId backfilled, prev status reinstated")
  void finalizeSnapshot_boundSlot_backfillsRefAndAgentId() {
    stubAgentOrigin();
    SlotEntity slot = boundSlot();
    slot.setStatus(SlotStatus.SNAPSHOTTING);
    slot.setPrevStatus(SlotStatus.PROVISIONED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    SnapshotEntity pending = new SnapshotEntity();
    pending.setSnapshotId("snap-9");
    pending.setSlotId("slot-agent-1");
    snapshotStore.save(pending);
    when(payloadStore.size("agent-ref-1")).thenReturn(42L);

    SnapshotEntity finalized =
        service.finalizeSnapshot("slot-agent-1", "snap-9", "agent-ref-1", null, 0L);

    assertThat(finalized.getSnapshotRef()).isEqualTo("agent-ref-1");
    assertThat(finalized.getAgentId())
        .as("the snapshot record of a bound slot belongs to its agent")
        .isEqualTo(AGENT_ID);
    assertThat(finalized.getSizeBytes()).isEqualTo(42L);
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(slot.getPrevStatus()).isNull();
  }

  @Test
  @DisplayName("finalizeSnapshot instanceless slot: agentId stays null")
  void finalizeSnapshot_instancelessSlot_agentIdNull() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);
    slot.setStatus(SlotStatus.SNAPSHOTTING);
    slot.setPrevStatus(SlotStatus.ALLOCATED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    SnapshotEntity pending = new SnapshotEntity();
    pending.setSnapshotId("snap-8");
    pending.setSlotId("slot-agent-1");
    snapshotStore.save(pending);
    when(payloadStore.size("local-ref-1")).thenReturn(7L);

    SnapshotEntity finalized =
        service.finalizeSnapshot("slot-agent-1", "snap-8", "local-ref-1", null, 0L);

    assertThat(finalized.getAgentId()).isNull();
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  @DisplayName("driverSnapshot: journal-reported sizeBytes flows into the outcome")
  void driverSnapshot_journalSizeBytesFlowsIntoOutcome() {
    SlotEntity slot = boundSlot();
    when(driver.snapshot(any(ShellRequest.class))).thenReturn("agent-ref-1");
    when(agentOperationService.snapshotSizeBytes("slot-agent-1", "agent-ref-1")).thenReturn(99L);

    SlotService.SnapshotOutcome outcome = service.driverSnapshot(slot);

    assertThat(outcome.ref()).isEqualTo("agent-ref-1");
    assertThat(outcome.sizeBytes()).isEqualTo(99L);
  }

  @Test
  @DisplayName("finalizeAcquire: stale prevStatus cleared to null (non-transitional invariant)")
  void finalizeAcquire_clearsStalePrevStatus() {
    stubAgentOrigin();
    SlotEntity slot = boundSlot();
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setPrevStatus(SlotStatus.ALLOCATED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    AcquireResult out = new AcquireResult(null, "final-name");

    SlotEntity finalized =
        service.finalizeAcquire("slot-agent-1", out, false, null, 0L, PlacementIdentity.PLATFORM);

    assertThat(finalized.getPrevStatus()).as("non-transitional prevStatus is always null").isNull();
    assertThat(finalized.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(finalized.getResourceName()).isEqualTo("final-name");
  }

  @Test
  @DisplayName(
      "deleteSnapshot with active tx: row deleted immediately, zero synchronizers (engine holds no payloads)")
  void deleteSnapshot_withActiveTx_rowOnlyZeroSynchronizers() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-1");
    snap.setSnapshotRef("ref-del-1");
    snapshotStore.save(snap);
    TransactionSynchronizationManager.initSynchronization();
    try {
      service.deleteSnapshot(snap, false, TriggerSource.API);

      assertThat(TransactionSynchronizationManager.getSynchronizations())
          .as("engine-side payload deletion is retired (agent-only C2 Task 3); nothing to defer")
          .isEmpty();
      assertThat(snapshotStore.findById("snap-del-1"))
          .as("the snapshot row is deleted immediately")
          .isEmpty();
      verify(payloadStore, never()).delete("ref-del-1");
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("deleteSnapshot PENDING row (ref null): row deleted, no payload synchronization")
  void deleteSnapshot_pendingRow_noPayloadDeletion() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-2");
    snap.setSnapshotRef(null);
    snapshotStore.save(snap);

    service.deleteSnapshot(snap, false, TriggerSource.API);

    assertThat(snapshotStore.findById("snap-del-2")).isEmpty();

    verify(payloadStore, never()).delete( anyString());

  }

  @Test
  @DisplayName(
      "deleteSnapshot agent-owned: refs push attached afterCommit and fired on agent's channel")
  void deleteSnapshot_agentOwned_pushesAgentRefsAfterCommit() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-3");
    snap.setSnapshotRef("ref-del-3");
    snap.setAgentId(AGENT_ID);
    snapshotStore.save(snap);
    TransactionSynchronizationManager.initSynchronization();
    try {
      service.deleteSnapshot(snap, false, TriggerSource.API);

      assertThat(snapshotStore.findById("snap-del-3")).isEmpty();
      assertThat(TransactionSynchronizationManager.getSynchronizations())
          .as("agent refs push is the single afterCommit synchronizer (engine payload leg retired)")
          .hasSize(1);

      verify(agentOperationService, never()).pushSnapshotRefs(anyString());
      TransactionSynchronizationManager.getSynchronizations()
          .forEach(TransactionSynchronization::afterCommit);

      verify(agentOperationService).pushSnapshotRefs(AGENT_ID);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("deleteSnapshot agent-owned without tx: pushes refs immediately (defensive branch)")
  void deleteSnapshot_agentOwned_withoutTx_pushesImmediately() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-5");
    snap.setSnapshotRef("ref-del-5");
    snap.setAgentId(AGENT_ID);
    snapshotStore.save(snap);

    service.deleteSnapshot(snap, false, TriggerSource.API);

    verify(agentOperationService).pushSnapshotRefs(AGENT_ID);
  }

  @Test
  @DisplayName("deleteSnapshot instanceless row: no agent refs push at all")
  void deleteSnapshot_localRow_neverPushesAgentRefs() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-4");
    snap.setSnapshotRef("ref-del-4");
    snapshotStore.save(snap);

    service.deleteSnapshot(snap, false, TriggerSource.API);

    assertThat(snapshotStore.findById("snap-del-4")).isEmpty();

    verify(agentOperationService, never()).pushSnapshotRefs( anyString());

  }

  @Test
  @DisplayName("findSnapshotOrThrow missing: NotFoundException(SNAPSHOT_NOT_FOUND)")
  void findSnapshotOrThrow_missing_throwsNotFound() {
    assertThatThrownBy(() -> service.findSnapshotOrThrow("no-such-snap"))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  @DisplayName("resolveInstanceDriver with lambda resolver: InternalErrorException (assembly gap)")
  void resolveInstanceDriver_lambdaResolver_failsFastOnAssemblyGap() {
    assertThatThrownBy(() -> service.resolveInstanceDriver(CATEGORY, INSTANCE_NAME))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("instance-addressed");
  }

  @Test
  @DisplayName("listSlotsForReconcile returns the instance's undeleted slot rows")
  void listSlotsForReconcile_returnsInstanceRows() {
    slotStore.save(boundSlot());

    when(slotStore.findByCategoryAndInstanceName(eq(CATEGORY), eq(INSTANCE_NAME)))
        .thenAnswer(
            inv ->
                slotStore.findAll().stream()
                    .filter(
                        e ->
                            CATEGORY.equals(e.getCategory())
                                && INSTANCE_NAME.equals(e.getInstanceName()))
                    .toList());

    var rows = service.listSlotsForReconcile(CATEGORY, INSTANCE_NAME);

    assertThat(rows).extracting(SlotEntity::getSlotId).containsExactly("slot-agent-1");
  }
}
