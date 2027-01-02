/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSeedPayload;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.engine.slot.service.AcquireRecoveryException;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.ServiceTestStubs;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static com.wxcount.kailash.engine.observability.ElapsedMillisMatchers.elapsedPhaseMillis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeTransitionTest {

  private static final String CATEGORY = "engine-test";

  private SlotRepository slotStore;
  private SnapshotRepository snapshotStore;
  private AuditService auditService;
  private SlotDriver driver;
  private KailashMetrics metrics;
  private InstanceService instanceService;
  private SlotService service;
  private SlotFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "test-root", UserRole.ROOT);
    slotStore = LoopbackRepositories.slotRepository();
    snapshotStore = LoopbackRepositories.snapshotRepository();
    auditService = mock(AuditService.class);
    driver = mock(SlotDriver.class);
    metrics = mock(KailashMetrics.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    instanceService = mock(InstanceService.class);

    when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "facade-it-instance"));
    when(instanceService.findInstance(CATEGORY, "facade-it-instance"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "facade-it-instance")));
    service =
        spy(
            new SlotService(
                new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
                slotStore,
                snapshotStore,
                SnapshotStoreProviders.empty(),
                new CategoryEnablement(
                    new MockEnvironment()
                        .withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
                    LoopbackRepositories.categoryEnablementRepository()),
                new SlotTimeoutProperties(),
                instanceService,
                mock(InstanceRepository.class),
                mock(CredentialGroupRepository.class),
                new MockEnvironment(),
                auditService,
                mock(AgentOperationService.class),
                mock(AgentRepository.class),
                absentRelayProvider(),
                mock(SnapshotQuotaGuard.class),
                StubPlacementInputs.affinityService(),
                mock(AuditQueryService.class),
                slot -> driver));
    AtomicReference<SlotFacade> self = new AtomicReference<>();
    facade =
        new SlotFacade(
            service,
            instanceService,
            new SlotWaitProperties(),
            d -> {},
            self::get,
            metrics,
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    self.set(facade);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> absentRelayProvider() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }

  private SlotEntity seedSlot(String slotId, SlotStatus status, SlotStatus prevStatus) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(CATEGORY);
    slot.setResourceName("idx-" + slotId);
    slot.setSpec(new EngineTestSlotSpec("idx-" + slotId, null));
    slot.setStatus(status);
    slot.setPrevStatus(prevStatus);
    slot.setOwner("u1");
    slot.setCreatedAt(Instant.now());
    slot.setStateChangedAt(Instant.now());
    slot.setExpiresAt(Instant.now().plusSeconds(3600));
    slotStore.save(slot);
    return slot;
  }

  private SlotEntity seedStuckSlot(String slotId, SlotStatus status, SlotStatus prevStatus) {
    SlotEntity slot = seedSlot(slotId, status, prevStatus);
    slot.setStateChangedAt(Instant.now().minusSeconds(3600));
    return slot;
  }

  private void seedSnapshot(String snapId, String slotId, String ref) {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(snapId);
    snap.setSlotId(slotId);
    snap.setSnapshotRef(ref);
    snap.setCreatedAt(Instant.now());
    snapshotStore.save(snap);
  }

  private AuditEventRecord lastAudit() {
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName("acquire (no seed): three-leg chain completes, slot ALLOCATED")
  void acquire_noSeed_completesAllocated() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f1", null);
    spec.setTimeoutSeconds(600);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));

    Slot slot = facade.acquire(new AcquireRequest(spec));

    assertThat(slot.status()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slotStore.findById(slot.slotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("driver"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("finalize"), eq("success"), elapsedPhaseMillis());
  }

  @Test
  @DisplayName("acquire (non-empty seed): driver.provision chained, slot PROVISIONED")
  void acquire_nonEmptySeed_completesProvisioned() {
    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f2", seed);
    spec.setTimeoutSeconds(600);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));

    Slot slot = facade.acquire(new AcquireRequest(spec));

    verify(driver, times(1))
        .provision(
            any(SeedRequest.class),
            argThat(p -> p instanceof EngineTestSeedPayload wrapped && wrapped.seed() == seed));
    assertThat(slot.status()).isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName(
      "acquire driver failure: abort leg deletes row + audit FAILURE + original exception rethrown")
  void acquire_driverFailure_abortsAndRethrows() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f3", null);
    spec.setTimeoutSeconds(600);
    IllegalStateException driverDown = new IllegalStateException("driver-down");
    driverDown.addSuppressed(new IllegalStateException("unrelated suppressed failure"));
    when(driver.acquire(any(ShellRequest.class))).thenThrow(driverDown);

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec))).isSameAs(driverDown);

    assertThat(slotStore.findAll()).as("abort deletes the row - zero remnants").isEmpty();
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("driver"), eq("failure"), elapsedPhaseMillis());
    verify(metrics, never()).recordSlotPhase(eq("acquire"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  void acquire_agentCleanupFailureRecovery_usesRealIdentityForAbort() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-recovery", null);
    spec.setTimeoutSeconds(600);
    IllegalStateException agentFailure =
        new IllegalStateException("acquire result serialization failed");
    agentFailure.addSuppressed(
        new AcquireRecoveryException(
            new AcquireResult(
                new SlotCredentials("real-user", "real-pass", null), "real-resource", null)));
    when(driver.acquire(any(ShellRequest.class))).thenThrow(agentFailure);

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec))).isSameAs(agentFailure);

    ArgumentCaptor<ShellRequest> abort = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(abort.capture());
    assertThat(abort.getValue().resourceName()).isEqualTo("real-resource");
    assertThat(abort.getValue().slotUsername()).isEqualTo("real-user");
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  void acquire_recoveryPersistFailure_stillDeprovisionsRealIdentity() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-recovery-persist-fail", null);
    spec.setTimeoutSeconds(600);
    IllegalStateException agentFailure =
        new IllegalStateException("acquire result serialization failed");
    agentFailure.addSuppressed(
        new AcquireRecoveryException(
            new AcquireResult(
                new SlotCredentials("real-user", "real-pass", null), "real-resource", null)));
    when(driver.acquire(any(ShellRequest.class))).thenThrow(agentFailure);
    doThrow(new IllegalStateException("recovery persist failed"))
        .when(service)
        .persistAcquireWriteBack(anyString(), any(AcquireResult.class));

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec))).isSameAs(agentFailure);

    ArgumentCaptor<ShellRequest> abort = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(abort.capture());
    assertThat(abort.getValue().resourceName()).isEqualTo("real-resource");
    assertThat(abort.getValue().slotUsername()).isEqualTo("real-user");
    assertThat(agentFailure.getSuppressed())
        .anyMatch(suppressed -> suppressed.getMessage().contains("recovery persist failed"));
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName(
      "acquire driver and abort cleanup failures: row retained for sweeper + audit FAILURE + driver exception rethrown")
  void acquire_driverAndCleanupFailures_retainsRowForSweeperAndRethrowsDriverFailure() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f3d", null);
    spec.setTimeoutSeconds(600);
    IllegalStateException driverDown = new IllegalStateException("driver-down");
    IllegalStateException cleanupFailure = new IllegalStateException("cleanup-failure");
    when(driver.acquire(any(ShellRequest.class))).thenThrow(driverDown);
    doThrow(cleanupFailure).when(driver).deprovision(any(ShellRequest.class));

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec))).isSameAs(driverDown);

    assertThat(slotStore.findAll())
        .as("abort retains the ALLOCATING row for sweeper retry")
        .singleElement()
        .satisfies(row -> assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATING));
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    verify(driver, times(1)).deprovision(any(ShellRequest.class));
  }

  @Test
  @DisplayName("acquire placement failure: one placement failure sample, no driver/finalize sample")
  void acquire_placementFailure_recordsFailureSampleOnly() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f3b", null);
    spec.setTimeoutSeconds(600);
    when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenThrow(
            new ServiceUnavailableException(
                SlotErrorCode.NO_CAPACITY, "all capacity of category " + CATEGORY + " is in use"));

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec)))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));

    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("placement"), eq("failure"), elapsedPhaseMillis());
    verify(metrics, never()).recordSlotPhase(eq("acquire"), eq("driver"), anyString(), anyLong());
    verify(metrics, never()).recordSlotPhase(eq("acquire"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  @DisplayName(
      "acquire write-back failure: placement/driver success samples + one write-back failure sample")
  void acquire_writeBackFailure_recordsWriteBackFailureSample() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-f3c", null);
    spec.setTimeoutSeconds(600);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> {
              slotStore.deleteById(inv.getArgument(0, ShellRequest.class).slotId());
              return new AcquireResult(
                  null,
                  inv.getArgument(0, ShellRequest.class).resourceName(),
                  new EngineTestConnection());
            });

    assertThatThrownBy(() -> facade.acquire(new AcquireRequest(spec)))
        .isInstanceOf(NotFoundException.class);

    assertThat(slotStore.findAll()).as("zero remnants after write-back failure + abort").isEmpty();
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("driver"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("acquire"), eq("write-back"), eq("failure"), elapsedPhaseMillis());
    verify(metrics, never())
        .recordSlotPhase(eq("acquire"), eq("provision"), anyString(), anyLong());
    verify(metrics, never()).recordSlotPhase(eq("acquire"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  @DisplayName("provision (null body): finalize leg flips PROVISIONED")
  void provision_nullBody_completesProvisioned() {
    seedSlot("prov-f4", SlotStatus.ALLOCATED, null);

    facade.provision("prov-f4", null);

    assertThat(slotStore.findById("prov-f4").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName("provision (non-null body): seed payload passed to driver, slot PROVISIONED")
  void provision_nonNullBody_completesProvisioned() {
    seedSlot("prov-f5", SlotStatus.ALLOCATED, null);
    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);

    facade.provision("prov-f5", new ProvisionRequest(seed));

    verify(driver)
        .provision(
            any(SeedRequest.class),
            argThat(p -> p instanceof EngineTestSeedPayload wrapped && wrapped.seed() == seed));
    assertThat(slotStore.findById("prov-f5").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName("releaseInternal: dispatches into orchestration and deletes rows")
  void releaseInternal_dispatchesIntoOrchestration() {
    seedSlot("rel-f6a", SlotStatus.ALLOCATED, null);
    seedSlot("rel-f6b", SlotStatus.PROVISIONED, null);

    facade.releaseInternal("rel-f6a", TriggerSource.SWEEPER);
    facade.releaseInternal("rel-f6b", TriggerSource.SWEEPER);

    assertThat(slotStore.findById("rel-f6a")).isEmpty();
    assertThat(slotStore.findById("rel-f6b")).isEmpty();

    verify(driver, times(1)).deprovision(argThat(s -> s != null && "rel-f6a".equals(s.slotId())));
    verify(driver, times(1)).deprovision(argThat(s -> s != null && "rel-f6b".equals(s.slotId())));
  }

  @Test
  @DisplayName(
      "snapshot: claim + driver IO + finalize chain, ref backfilled, prev status restored, DTO returned")
  void snapshot_completesAndBackfillsRef() {
    seedSlot("snap-f7", SlotStatus.PROVISIONED, null);
    when(driver.snapshot(any(ShellRequest.class))).thenReturn("ref-1");

    Snapshot snapshot = facade.snapshot("snap-f7", null);

    assertThat(snapshot.snapshotId()).isNotNull();
    assertThat(snapshot.slotId()).isEqualTo("snap-f7");
    SlotEntity row = slotStore.findById("snap-f7").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(snapshotStore.findById(snapshot.snapshotId()).orElseThrow().getSnapshotRef())
        .isEqualTo("ref-1");
  }

  @Test
  @DisplayName("snapshot as non-owner USER: 403 at claim leg, driver untouched")
  void snapshot_nonOwnerUser_forbidden() {
    seedSlot("snap-f8", SlotStatus.PROVISIONED, null);
    AuthContext.set("9", "mallory", UserRole.USER);

    assertThatThrownBy(() -> facade.snapshot("snap-f8", null))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("belongs to another user");

    verify(driver, never()).snapshot( any( ShellRequest.class));

    assertThat(slotStore.findById("snap-f8").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName(
      "snapshot driver failure: abort leg deletes PENDING row + restores prev status + rethrows")
  void snapshot_driverFailure_abortsAndRestores() {
    seedSlot("snap-f9", SlotStatus.ALLOCATED, null);
    IllegalStateException esDown = new IllegalStateException("es-down");
    when(driver.snapshot(any(ShellRequest.class))).thenThrow(esDown);

    assertThatThrownBy(() -> facade.snapshot("snap-f9", null)).isSameAs(esDown);

    SlotEntity row = slotStore.findById("snap-f9").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(snapshotStore.findBySlotId("snap-f9")).as("PENDING row deleted").isEmpty();
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
  }

  @Test
  @DisplayName("reconcileStuckSlot ALLOCATING: deprovision (outside tx) + row deleted")
  void reconcileStuckSlot_allocating_deprovisionAndDelete() {
    SlotEntity stuck = seedStuckSlot("stuck-f10", SlotStatus.ALLOCATING, null);

    facade.reconcileStuckSlot(stuck);

    verify(driver, times(1)).deprovision(argThat(s -> s != null && "stuck-f10".equals(s.slotId())));
    assertThat(slotStore.findById("stuck-f10")).isEmpty();
  }

  @Test
  @DisplayName(
      "reconcileStuckSlot RELEASING: deprovision redone + release finalize leg deletes row")
  void reconcileStuckSlot_releasing_redoesDeprovisionAndDeletes() {
    SlotEntity stuck = seedStuckSlot("stuck-f11", SlotStatus.RELEASING, SlotStatus.PROVISIONED);

    facade.reconcileStuckSlot(stuck);

    verify(driver, times(1)).deprovision(argThat(s -> s != null && "stuck-f11".equals(s.slotId())));
    assertThat(slotStore.findById("stuck-f11")).isEmpty();
  }

  @Test
  @DisplayName("reconcileStuckSlot PROVISIONING: marks FAILED, driver untouched")
  void reconcileStuckSlot_provisioning_marksFailed() {
    SlotEntity stuck = seedStuckSlot("stuck-f12", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);

    facade.reconcileStuckSlot(stuck);

    verify(driver, never()).deprovision( any( ShellRequest.class));

    assertThat(slotStore.findById("stuck-f12").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.FAILED);
  }

  @Test
  @DisplayName(
      "reconcileStuckSlot SNAPSHOTTING: PENDING row deleted, backfilled row kept, prev status restored")
  void reconcileStuckSlot_snapshotting_pendingSplit() {
    SlotEntity stuck = seedStuckSlot("stuck-f13", SlotStatus.SNAPSHOTTING, SlotStatus.PROVISIONED);
    seedSnapshot("stuck-f13-p", "stuck-f13", null);
    seedSnapshot("stuck-f13-done", "stuck-f13", "ref-kept");

    facade.reconcileStuckSlot(stuck);

    assertThat(snapshotStore.findById("stuck-f13-p")).isEmpty();
    assertThat(snapshotStore.findById("stuck-f13-done")).isPresent();
    SlotEntity row = slotStore.findById("stuck-f13").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
  }

  @Test
  @DisplayName("reconcileStuckSlot RESTORING: prev status restored, driver untouched")
  void reconcileStuckSlot_restoring_restoresPrev() {
    SlotEntity stuck = seedStuckSlot("stuck-f14", SlotStatus.RESTORING, SlotStatus.ALLOCATED);

    facade.reconcileStuckSlot(stuck);

    verify(driver, never()).deprovision( any( ShellRequest.class));

    SlotEntity row = slotStore.findById("stuck-f14").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(row.getPrevStatus()).isNull();
  }

  @Test
  @DisplayName(
      "reconcileStuckSlot claim miss (fresh transitional row): skipped silently, row untouched")
  void reconcileStuckSlot_claimMiss_skips() {
    SlotEntity fresh = seedSlot("stuck-f15", SlotStatus.ALLOCATING, null);

    facade.reconcileStuckSlot(fresh);

    verify(driver, never()).deprovision( any( ShellRequest.class));

    assertThat(slotStore.findById("stuck-f15").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATING);
  }

  @Test
  @DisplayName("reconcileStuckSlot claim miss: all remaining transitional states skip driver IO")
  void reconcileStuckSlot_claimMiss_skipsAllRemainingTransitionalStates() {
    for (SlotStatus status :
        List.of(
            SlotStatus.RELEASING,
            SlotStatus.PROVISIONING,
            SlotStatus.SNAPSHOTTING,
            SlotStatus.RESTORING)) {
      SlotEntity fresh = seedSlot("stuck-fresh-" + status.name(), status, SlotStatus.ALLOCATED);

      facade.reconcileStuckSlot(fresh);

      assertThat(slotStore.findById(fresh.getSlotId()).orElseThrow().getStatus()).isEqualTo(status);
    }

    verify(driver, never()).deprovision( any( ShellRequest.class));

  }

  @Test
  @DisplayName(
      "reconcileStuckSlot pooled PROVISIONING: stale revoke marker returns without state write")
  void reconcileStuckSlot_pooledProvisioningStaleMarker_returnsAfterDeprovision() {
    SlotEntity stuck = seedStuckSlot("stuck-pooled", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    stuck.setPoolResourceId("pool-1");
    doReturn(false).when(service).markRevokedProvisioningFailed("stuck-pooled");
    PoolFacade poolFacade = mock(PoolFacade.class);
    PoolFacade.RevokedLease lease = mock(PoolFacade.RevokedLease.class);
    when(poolFacade.beginRevoke(eq("stuck-pooled"), any(), anyLong())).thenReturn(lease);
    org.springframework.test.util.ReflectionTestUtils.setField(facade, "poolFacade", poolFacade);

    facade.reconcileStuckSlot(stuck);

    verify(poolFacade).revokeLease(lease, false);
    verify(driver, never()).deprovision(any(ShellRequest.class));
    assertThat(slotStore.findById("stuck-pooled").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONING);
  }

  @Test
  @DisplayName(
      "reconcileStuckSlot with non-transitional status: InternalErrorException (unreachable guard)")
  void reconcileStuckSlot_nonTransitional_failFast() {
    SlotEntity row = seedSlot("stuck-f16", SlotStatus.ALLOCATED, null);

    assertThatThrownBy(() -> facade.reconcileStuckSlot(row))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("only accepts transitional states");
  }
}
