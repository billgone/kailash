/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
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
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SlotServiceTransitionTest {

  private static final String CATEGORY = "engine-test";
  private static final String OWNER_ID = "u2";

  private SlotRepository slotStore;
  private SnapshotRepository snapshotStore;
  private SnapshotStore snapshotPayloadStore;
  private InstanceService instanceService;
  private AuditService auditService;
  private SlotDriver driver;
  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @AfterEach
  void tearDownAuth() {
    AuthContext.clear();
  }

  @BeforeEach
  void setUp() {
    AuthContext.set(String.valueOf(OWNER_ID), "it-runner", UserRole.USER);
    slotStore = LoopbackRepositories.slotRepository();
    snapshotStore = LoopbackRepositories.snapshotRepository();
    snapshotPayloadStore = mock(SnapshotStore.class);
    instanceService = mock(InstanceService.class);

    org.mockito.Mockito.lenient()
        .when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "engine-1"));
    org.mockito.Mockito.lenient()
        .when(instanceService.findInstance(CATEGORY, "engine-1"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "engine-1")));
    auditService = mock(AuditService.class);
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    service = newService(enabledEnablement());
  }

  private SlotService newService(CategoryEnablement enablement) {
    return new SlotService(
        engineTestSpecModules(),
        slotStore,
        snapshotStore,
        SnapshotStoreProviders.of(snapshotPayloadStore),
        enablement,
        new SlotTimeoutProperties(),
        instanceService,
        mock(InstanceRepository.class),
        ServiceTestStubs.credentialGroupRepository(),
        new MockEnvironment(),
        auditService,
        mock(AgentOperationService.class),
        mock(AgentRepository.class),
        absentRelayProvider(),
        mock(SnapshotQuotaGuard.class),
        StubPlacementInputs.affinityService(),
        mock(AuditQueryService.class),
        slot -> driver);
  }

  private static CategoryEnablement enabledEnablement() {
    return new CategoryEnablement(
        new MockEnvironment().withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
        LoopbackRepositories.categoryEnablementRepository());
  }

  private static SpecModuleRegistry engineTestSpecModules() {
    return new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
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

    slot.setConnection(new EngineTestConnection());
    slot.setStatus(status);
    slot.setPrevStatus(prevStatus);
    slot.setOwner(OWNER_ID);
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

  private SnapshotEntity seedSnapshot(String snapId, String slotId, String ref) {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(snapId);
    snap.setSlotId(slotId);
    snap.setSnapshotRef(ref);
    snap.setCreatedAt(Instant.now());
    snapshotStore.save(snap);
    return snap;
  }

  private AuditEventRecord lastAudit() {
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName(
      "assembleAndPersistAllocating: row INSERTed as ALLOCATING with stateChangedAt stamp and owner")
  void assembleAndPersistAllocating_stampsAllocatingStateChangedAtAndOwner() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-a1", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);

    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATING);
    assertThat(slot.getStateChangedAt())
        .as("tx1 claim timestamp (the reconciliation stuck-detection basis)")
        .isNotNull();
    assertThat(slot.getOwner()).isEqualTo(OWNER_ID);
    assertThat(slotStore.findById(slot.getSlotId())).isPresent();
  }

  @Test
  @DisplayName(
      "assembleAndPersistAllocating with placed instance: reported slot domain overrides resourceName")
  void assembleAndPersistAllocating_pickResourceSlotPresent_overridesResourceName() {
    SlotService slottedService =
        new SlotService(
            new SpecModuleRegistry(List.of(new SlottedEngineTestSpecModule())),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.of(snapshotPayloadStore),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            auditService,
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            absentRelayProvider(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory(CATEGORY);
    instance.setName("engine-1");
    instance.setEndpoint("http://engine-1:9000");
    instance.setCapacity(4);
    when(instanceService.selectAndLock(eq(CATEGORY), any(), any(), any(), any()))
        .thenReturn(new PlacedInstance(instance, List.of("0", "1"), false, false));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-a2", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        slottedService.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);

    assertThat(slot.getInstanceName()).isEqualTo("engine-1");
    assertThat(slot.getResourceName())
        .as("the positional resource slot overrides the random name")
        .isEqualTo("2");
  }

  static final class SlottedEngineTestSpecModule extends EngineTestSpecModule {
    @Override
    public int resourceSlotCount() {
      return 16;
    }
  }

  @Test
  @DisplayName(
      "driverAcquire: applies driver writeback (credentials, resourceName, connection) onto entity")
  void driverAcquire_appliesWritebackOntoEntity() {
    SlotEntity slot = seedSlot("acq-3", SlotStatus.ALLOCATING, null);
    SlotCredentials credentials = new SlotCredentials("u", "p", null);
    EngineTestConnection connection = new EngineTestConnection();
    when(driver.acquire(any(ShellRequest.class)))
        .thenReturn(new AcquireResult(credentials, "real-name", connection));

    AcquireResult out = service.driverAcquire(slot, null);

    assertThat(slot.getCredentials()).isEqualTo(credentials);
    assertThat(slot.getResourceName()).isEqualTo("real-name");
    assertThat(slot.getConnection())
        .as("connection has no instance-level fallback -- the driver-written value is final")
        .isSameAs(connection);
    assertThat(out.resourceName()).isEqualTo("real-name");
  }

  @Test
  @DisplayName(
      "finalizeAcquire (no seed): ALLOCATED, prevStatus null, stateChangedAt re-stamped, audit SUCCESS")
  void finalizeAcquire_noSeed_flipsAllocated() {
    SlotEntity slot = seedSlot("acq-5", SlotStatus.ALLOCATING, null);
    slot.setPrevStatus(null);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    EngineTestConnection connection = new EngineTestConnection();
    AcquireResult out =
        new AcquireResult(new SlotCredentials("u", "p", null), "real-name", connection);

    SlotEntity finalized =
        service.finalizeAcquire(
            "acq-5", out, false, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);

    assertThat(finalized.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(finalized.getResourceGeneration()).as("acquire 成功落库必须把资源代际从 0 推进到 1").isEqualTo(1);
    assertThat(finalized.getCredentials()).isNotNull();
    assertThat(finalized.getResourceName()).isEqualTo("real-name");
    assertThat(finalized.getConnection())
        .as(
            "tx2 backfills the driver-written connection (kills a finalizeAcquire"
                + " applyConnection removal mutation)")
        .isSameAs(connection);
    assertThat(finalized.getPrevStatus()).as("non-transitional is always null invariant").isNull();
    assertThat(finalized.getStateChangedAt()).isAfter(staleStamp);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
  }

  @Test
  @DisplayName("finalizeAcquire (seeded): PROVISIONED; wrong status -> IllegalStateException")
  void finalizeAcquire_seeded_flipsProvisioned_andRejectsWrongStatus() {
    seedSlot("acq-6a", SlotStatus.ALLOCATING, null);
    AcquireResult out = new AcquireResult(null, "real-name");

    SlotEntity seeded =
        service.finalizeAcquire(
            "acq-6a", out, true, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);
    assertThat(seeded.getStatus()).isEqualTo(SlotStatus.PROVISIONED);

    seedSlot("acq-6b", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(
            () ->
                service.finalizeAcquire(
                    "acq-6b",
                    out,
                    true,
                    null,
                    System.currentTimeMillis(),
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected ALLOCATING at finalize");
  }

  @Test
  @DisplayName(
      "persistAcquireWriteBack: real write-back persisted; wrong status -> IllegalStateException")
  void persistAcquireWriteBack_persistsRealWriteBack_andRejectsWrongStatus() {
    SlotEntity allocating = seedSlot("acq-6c", SlotStatus.ALLOCATING, null);
    Instant staleStamp = allocating.getStateChangedAt();
    EngineTestConnection connection = new EngineTestConnection();
    AcquireResult out =
        new AcquireResult(
            new SlotCredentials("real-u", "real-p", null), "kg_12345678_real", connection);

    service.persistAcquireWriteBack("acq-6c", out);

    SlotEntity row = slotStore.findById("acq-6c").orElseThrow();
    assertThat(row.getResourceName())
        .as("the DB row carries the real schema before the follow-up provision is dispatched")
        .isEqualTo("kg_12345678_real");
    assertThat(row.getCredentials().username()).isEqualTo("real-u");
    assertThat(row.getConnection()).isSameAs(connection);
    assertThat(row.getStatus()).as("仍是 ALLOCATING 过渡态").isEqualTo(SlotStatus.ALLOCATING);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).as("sweeper 阈值锚点不动").isEqualTo(staleStamp);
    assertThat(row.getResourceGeneration()).as("资源代际只归 tx2 finalize 推进").isZero();

    seedSlot("acq-6d", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.persistAcquireWriteBack("acq-6d", out))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected ALLOCATING at persist write-back");
  }

  @Test
  @DisplayName("abortAcquire: ALLOCATING row deleted + audit ACQUIRE/FAILURE")
  void abortAcquire_deletesRowAndAuditsFailure() {
    SlotEntity slot = seedSlot("acq-7", SlotStatus.ALLOCATING, null);

    service.abortAcquire(
        slot, new IllegalStateException("driver-down"), System.currentTimeMillis(), true);

    assertThat(slotStore.findById("acq-7")).isEmpty();
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(audit.failureReason()).contains("driver-down");
  }

  @Test
  @DisplayName(
      "claimProvisioning: transitional -> 409 SLOT_TRANSITIONAL; PROVISIONED -> 409 SLOT_STATE_CONFLICT")
  void claimProvisioning_conflictSplit() {
    SlotEntity transitional = seedSlot("prov-8a", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    assertThatThrownBy(() -> service.claimProvisioning(transitional, null))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));

    SlotEntity provisioned = seedSlot("prov-8b", SlotStatus.PROVISIONED, null);
    assertThatThrownBy(() -> service.claimProvisioning(provisioned, null))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName(
      "finalizeProvision: PROVISIONED + prevStatus null + stateChangedAt stamped + audit SUCCESS")
  void finalizeProvision_flipsProvisioned() {
    SlotEntity slot = seedSlot("prov-9", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);

    service.finalizeProvision("prov-9", null, System.currentTimeMillis());

    SlotEntity row = slotStore.findById("prov-9").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.PROVISION);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
  }

  @Test
  @DisplayName(
      "failProvision: row FAILED terminal + prevStatus null + stateChangedAt stamped; missing row skipped")
  void failProvision_marksFailed_andSkipsMissingRow() {
    SlotEntity slot = seedSlot("prov-10", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);

    service.failProvision(
        slot, null, new IllegalStateException("boom"), System.currentTimeMillis());

    SlotEntity row = slotStore.findById("prov-10").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);

    verify(slotStore, times(2)).save(slot);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.PROVISION);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);

    SlotEntity ghost = seedSlot("prov-10b", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    slotStore.deleteById("prov-10b");
    service.failProvision(
        ghost, null, new IllegalStateException("boom2"), System.currentTimeMillis());
  }

  @Test
  @DisplayName("guardDeprovision: same generation and legacy zero pass; stale generation gets 404")
  void guardDeprovision_sameGenerationPasses_staleGetsNotFound() {
    SlotEntity current = seedSlot("rel-guard-current", SlotStatus.RELEASING, SlotStatus.ALLOCATED);
    current.setResourceGeneration(4);
    when(slotStore.guardResourceGeneration("rel-guard-current", 4)).thenReturn(1);
    assertThatCode(() -> service.guardDeprovision(current)).doesNotThrowAnyException();

    SlotEntity legacy = seedSlot("rel-guard-legacy", SlotStatus.ALLOCATING, null);
    when(slotStore.guardResourceGeneration("rel-guard-legacy", 0)).thenReturn(1);
    assertThatCode(() -> service.guardDeprovision(legacy)).doesNotThrowAnyException();

    SlotEntity stale = seedSlot("rel-guard-stale", SlotStatus.RELEASING, SlotStatus.ALLOCATED);
    stale.setResourceGeneration(4);
    when(slotStore.guardResourceGeneration("rel-guard-stale", 4)).thenReturn(0);
    assertThatThrownBy(() -> service.guardDeprovision(stale))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_NOT_FOUND);
              assertThat(e.getMessage()).contains("refuse stale deprovision");
            });
  }

  @Test
  @DisplayName("claimRelease on disabled category: 400 CATEGORY_DISABLED, row untouched")
  void claimRelease_disabledCategory_throws400() {
    SlotService disabledService =
        newService(
            new CategoryEnablement(
                new MockEnvironment(), LoopbackRepositories.categoryEnablementRepository()));
    SlotEntity slot = seedSlot("rel-11", SlotStatus.PROVISIONED, null);

    assertThatThrownBy(() -> disabledService.claimRelease(slot))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThat(slotStore.findById("rel-11").orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName(
      "claimRelease on FAILED slot: WARN logged; finalize deletes row + audit RELEASE/SUCCESS")
  void claimRelease_failedSlot_warnsAndFinalizeDeletes() {
    Logger logger = (Logger) LoggerFactory.getLogger(SlotService.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      SlotEntity slot = seedSlot("rel-12", SlotStatus.FAILED, null);

      service.claimRelease(slot);
      service.finalizeRelease("rel-12", TriggerSource.API, System.currentTimeMillis());

      assertThat(slotStore.findById("rel-12")).isEmpty();
      assertThat(
              appender.list.stream()
                  .filter(e -> e.getLevel() == Level.WARN)
                  .map(ILoggingEvent::getFormattedMessage))
          .anySatisfy(msg -> assertThat(msg).contains("returning FAILED slot").contains("rel-12"));
      AuditEventRecord audit = lastAudit();
      assertThat(audit.eventType()).isEqualTo(AuditEventType.RELEASE);
      assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    } finally {
      logger.detachAppender(appender);
    }
  }

  @Test
  @DisplayName(
      "revertRelease: restores prev status + prevStatus null + stateChangedAt stamped + audit FAILURE")
  void revertRelease_restoresPrevStatus() {
    SlotEntity slot = seedSlot("rel-13", SlotStatus.RELEASING, SlotStatus.PROVISIONED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    Instant before = Instant.now();

    service.revertRelease(
        "rel-13",
        new IllegalStateException("infra-down"),
        TriggerSource.API,
        System.currentTimeMillis());

    SlotEntity row = slotStore.findById("rel-13").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);

    assertThat(row.getExpiresAt())
        .as("revert must extend expiresAt by one scan-interval (60s default)")
        .isAfter(before.plusSeconds(55))
        .isBefore(before.plusSeconds(65));
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.RELEASE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
  }

  @Test
  void revertRelease_deprovisionFailed_marksFailedWithoutExtendingExpiry() {
    SlotEntity slot = seedSlot("rel-13-deprov", SlotStatus.RELEASING, SlotStatus.PROVISIONED);
    Instant expiry = Instant.now().plusSeconds(120);
    slot.setExpiresAt(expiry);
    slotStore.save(slot);

    service.revertRelease(
        "rel-13-deprov",
        new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, "role cleanup failed"),
        TriggerSource.API,
        System.currentTimeMillis());

    SlotEntity row = slotStore.findById("rel-13-deprov").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getCredentialGroupLeftAt()).isNull();
    assertThat(row.getExpiresAt()).isEqualTo(expiry);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.detailJson())
        .contains("\"credentialGroupLeft\":false", "\"releaseResultUnknown\":true");
  }

  @Test
  @DisplayName(
      "claimSnapshotting: flips SNAPSHOTTING with prevStatus + inserts PENDING snapshot row (ref=null)")
  void claimSnapshotting_flipsAndInsertsPendingRow() {
    SlotEntity slot = seedSlot("snap-14", SlotStatus.ALLOCATED, null);

    SnapshotEntity snap = service.claimSnapshotting(slot, true);

    SlotEntity row = slotStore.findById("snap-14").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.SNAPSHOTTING);
    assertThat(row.getPrevStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(snap.getSnapshotRef()).as("a PENDING row has ref=NULL; tx2 backfills it").isNull();
    assertThat(snapshotStore.findById(snap.getSnapshotId())).isPresent();
    assertThat(snap.getSlotId()).isEqualTo("snap-14");

    assertThat(snap.getOwner()).isEqualTo(OWNER_ID);
    assertThat(snap.getCategory()).isEqualTo(CATEGORY);
  }

  @Test
  @DisplayName("claimSnapshotting: stamps tenantId from the slot row onto the PENDING row")
  void claimSnapshotting_stampsTenantIdFromSlot() {
    SlotEntity slot = seedSlot("snap-14b", SlotStatus.ALLOCATED, null);
    slot.setTenantId("tenant-a");

    SnapshotEntity snap = service.claimSnapshotting(slot, true);

    assertThat(snap.getTenantId())
        .as("the PENDING row freezes the slot's tenantId at claim time")
        .isEqualTo("tenant-a");
  }

  @Test
  @DisplayName("claimRestoring: flips RESTORING with prevStatus recorded")
  void claimRestoring_flipsRestoring() {
    SlotEntity slot = seedSlot("snap-15", SlotStatus.PROVISIONED, null);

    service.claimRestoring(slot);

    SlotEntity row = slotStore.findById("snap-15").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.RESTORING);
    assertThat(row.getPrevStatus()).isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName("claimStateNeutral on transitional row: 409 SLOT_TRANSITIONAL (SNAP<->SNAP guard)")
  void claimStateNeutral_transitionalRow_throws409() {
    SlotEntity slot = seedSlot("snap-16", SlotStatus.SNAPSHOTTING, SlotStatus.ALLOCATED);

    assertThatThrownBy(() -> service.claimSnapshotting(slot, true))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));
  }

  @Test
  @DisplayName("claimStateNeutral: claim misses (0 rows) -> requireClaimable split throws")
  void claimStateNeutral_claimMiss_fallsToRequireClaimable() {

    when(slotStore.claimTransition(anyString(), any(), any(), any(Instant.class))).thenReturn(0);
    SlotEntity slot = seedSlot("snap-17", SlotStatus.ALLOCATED, null);

    assertThatThrownBy(() -> service.claimRestoring(slot))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName(
      "finalizeSnapshot: restores prev status, ref + sizeBytes backfilled, stateChangedAt stamped,"
          + " audit SUCCESS")
  void finalizeSnapshot_restoresPrevAndBackfillsRef() {
    SlotEntity slot = seedSlot("snap-18", SlotStatus.SNAPSHOTTING, SlotStatus.FAILED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    seedSnapshot("snap-18-p", "snap-18", null);

    when(snapshotPayloadStore.size("ref-1")).thenReturn(42L);

    SnapshotEntity snap =
        service.finalizeSnapshot("snap-18", "snap-18-p", "ref-1", null, System.currentTimeMillis());

    SlotEntity row = slotStore.findById("snap-18").orElseThrow();
    assertThat(row.getStatus())
        .as("the pre-restore state comes from prevStatus -- FAILED is not promoted")
        .isEqualTo(SlotStatus.FAILED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
    assertThat(snap.getSnapshotRef()).isEqualTo("ref-1");
    assertThat(snap.getSizeBytes()).as("tx2 backfills the payload byte size").isEqualTo(42L);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
  }

  @Test
  @DisplayName(
      "finalizeSnapshot: store.size fails -> sizeBytes null, row still saved, audit SUCCESS")
  void finalizeSnapshot_sizeUnavailable_backfillsNull() {
    SlotEntity slot = seedSlot("snap-18b", SlotStatus.SNAPSHOTTING, SlotStatus.FAILED);
    seedSnapshot("snap-18b-p", "snap-18b", null);
    when(snapshotPayloadStore.size("ref-1"))
        .thenThrow(new SnapshotStoreException("illegal snapshotRef (demo-style underscore)"));

    SnapshotEntity snap =
        service.finalizeSnapshot(
            "snap-18b", "snap-18b-p", "ref-1", null, System.currentTimeMillis());

    assertThat(snap.getSnapshotRef()).isEqualTo("ref-1");
    assertThat(snap.getSizeBytes())
        .as("size unavailable -> NULL, not counted against quota (D3)")
        .isNull();
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
  }

  @Test
  @DisplayName("deleteSnapshot: row deleted, engine issues zero local payload ops")
  void deleteSnapshot_deletesRowWithoutLocalPayloadOps() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-1");
    snap.setSnapshotRef("del-ref-1");

    service.deleteSnapshot(snap, false, TriggerSource.API);

    assertThat(snapshotStore.findById("snap-del-1")).as("the snapshot row is deleted").isEmpty();
    verifyNoInteractions(snapshotPayloadStore);
  }

  @Test
  @DisplayName("finalizeSnapshot with PENDING row missing: IllegalStateException")
  void finalizeSnapshot_pendingRowMissing_failFast() {
    seedSlot("snap-19", SlotStatus.SNAPSHOTTING, SlotStatus.ALLOCATED);

    assertThatThrownBy(
            () ->
                service.finalizeSnapshot(
                    "snap-19", "ghost-snap", "ref-1", null, System.currentTimeMillis()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("PENDING snapshot row missing");
  }

  @Test
  @DisplayName(
      "abortSnapshot: restores prev status + stateChangedAt stamped + PENDING row deleted + audit FAILURE")
  void abortSnapshot_restoresPrevAndDeletesPending() {
    SlotEntity slot = seedSlot("snap-20", SlotStatus.SNAPSHOTTING, SlotStatus.PROVISIONED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    seedSnapshot("snap-20-p", "snap-20", null);

    service.abortSnapshot(
        "snap-20", "snap-20-p", new IllegalStateException("es-down"), System.currentTimeMillis());

    SlotEntity row = slotStore.findById("snap-20").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
    assertThat(snapshotStore.findById("snap-20-p")).isEmpty();
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
  }

  @Test
  @DisplayName(
      "finalizeRestore: restores prev status + stateChangedAt stamped; snapshot row missing -> ISE")
  void finalizeRestore_restoresPrev_andRejectsMissingSnapshotRow() {
    SlotEntity slot = seedSlot("snap-21", SlotStatus.RESTORING, SlotStatus.ALLOCATED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    seedSnapshot("snap-21-p", "snap-21", "ref-9");

    service.finalizeRestore("snap-21", "snap-21-p", System.currentTimeMillis());

    SlotEntity row = slotStore.findById("snap-21").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_RESTORE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);

    seedSlot("snap-21b", SlotStatus.RESTORING, SlotStatus.ALLOCATED);
    assertThatThrownBy(
            () -> service.finalizeRestore("snap-21b", "ghost", System.currentTimeMillis()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot row vanished during restore");
  }

  @Test
  @DisplayName("revertRestore: restores prev status + stateChangedAt stamped + audit FAILURE")
  void revertRestore_restoresPrevStatus() {
    SlotEntity slot = seedSlot("snap-22", SlotStatus.RESTORING, SlotStatus.PROVISIONED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);

    service.revertRestore(
        "snap-22", "snap-22-p", new IllegalStateException("es-down"), System.currentTimeMillis());

    SlotEntity row = slotStore.findById("snap-22").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
    AuditEventRecord audit = lastAudit();
    assertThat(audit.eventType()).isEqualTo(AuditEventType.SNAPSHOT_RESTORE);
    assertThat(audit.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
  }

  @Test
  @DisplayName(
      "claimStuckSlot: claims stuck row (re-stamps stateChangedAt); fresh transitional row not claimed")
  void claimStuckSlot_twoOutcomes() {
    SlotEntity stuck = seedStuckSlot("stuck-23a", SlotStatus.ALLOCATING, null);
    Instant beforeClaim = stuck.getStateChangedAt();

    assertThat(service.claimStuckSlot("stuck-23a", SlotStatus.ALLOCATING)).isTrue();
    assertThat(stuck.getStateChangedAt())
        .as("claim marks itself by re-stamping stateChangedAt")
        .isAfter(beforeClaim);

    SlotEntity fresh = seedSlot("stuck-23b", SlotStatus.ALLOCATING, null);
    assertThat(service.claimStuckSlot("stuck-23b", SlotStatus.ALLOCATING))
        .as("a row freshly in a transitional state (< threshold) is not claimed")
        .isFalse();
    assertThat(fresh.getStateChangedAt()).isNotNull();
  }

  @Test
  @DisplayName("reconcileAllocating: row deleted; wrong status -> IllegalStateException")
  void reconcileAllocating_deletesRow_andRejectsWrongStatus() {
    seedSlot("rec-24a", SlotStatus.ALLOCATING, null);
    service.reconcileAllocating("rec-24a", System.currentTimeMillis());
    assertThat(slotStore.findById("rec-24a")).isEmpty();

    seedSlot("rec-24b", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.reconcileAllocating("rec-24b", System.currentTimeMillis()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected ALLOCATING at reconcile");
  }

  @Test
  @DisplayName("reconcileProvisioning: marks FAILED + prevStatus null + stateChangedAt stamped")
  void reconcileProvisioning_marksFailed() {
    SlotEntity slot = seedSlot("rec-25", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);

    service.reconcileProvisioning("rec-25");

    SlotEntity row = slotStore.findById("rec-25").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);

    verify(slotStore, times(2)).save(slot);
  }

  @Test
  @DisplayName(
      "reconcileSnapshotting: deletes PENDING (ref=null) rows, keeps backfilled ones, restores prev status")
  void reconcileSnapshotting_pendingSplit() {
    SlotEntity slot = seedSlot("rec-26a", SlotStatus.SNAPSHOTTING, SlotStatus.PROVISIONED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);
    seedSnapshot("rec-26a-p", "rec-26a", null);
    seedSnapshot("rec-26a-done", "rec-26a", "ref-kept");

    int deleted = service.reconcileSnapshotting("rec-26a");

    assertThat(deleted).isEqualTo(1);
    assertThat(snapshotStore.findById("rec-26a-p")).isEmpty();
    assertThat(snapshotStore.findById("rec-26a-done"))
        .as("a snapshot row whose ref is already persisted is kept, not lost")
        .isPresent();
    SlotEntity row = slotStore.findById("rec-26a").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);
  }

  @Test
  @DisplayName("reconcileRestoring: restores prev status; wrong status -> IllegalStateException")
  void reconcileRestoring_restoresPrev_andRejectsWrongStatus() {
    SlotEntity slot = seedSlot("rec-27a", SlotStatus.RESTORING, SlotStatus.ALLOCATED);
    Instant staleStamp = Instant.now().minusSeconds(60);
    slot.setStateChangedAt(staleStamp);

    service.reconcileRestoring("rec-27a");

    SlotEntity row = slotStore.findById("rec-27a").orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(row.getPrevStatus()).isNull();
    assertThat(row.getStateChangedAt()).isAfter(staleStamp);

    seedSlot("rec-27b", SlotStatus.PROVISIONED, null);
    assertThatThrownBy(() -> service.reconcileRestoring("rec-27b"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected RESTORING at reconcile");
  }

  @Test
  @DisplayName(
      "find* read paths: present returns value; missing -> empty / SLOT_NOT_FOUND / SNAPSHOT_NOT_FOUND")
  void findPaths_presentAndMissing() {
    seedSlot("find-28", SlotStatus.ALLOCATED, null);
    seedSnapshot("find-28-s", "find-28", "ref-1");

    assertThat(service.findSlot("find-28")).isPresent();
    assertThat(service.findSlot("ghost")).isEmpty();
    assertThat(service.findSlotOrThrow("find-28").getSlotId()).isEqualTo("find-28");
    assertThatThrownBy(() -> service.findSlotOrThrow("ghost"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_NOT_FOUND));
    assertThat(service.findSnapshotOrThrow("find-28-s").getSlotId()).isEqualTo("find-28");
    assertThatThrownBy(() -> service.findSnapshotOrThrow("ghost"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_NOT_FOUND));
  }

  @Test
  @DisplayName(
      "requireClaimable: missing -> 404; transitional -> 409 SLOT_TRANSITIONAL; else -> 409 SLOT_STATE_CONFLICT")
  void requireClaimable_threeWaySplit() {
    assertThatThrownBy(() -> service.requireClaimable("ghost", SlotStatus.ALLOCATED))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_NOT_FOUND));

    seedSlot("req-29a", SlotStatus.PROVISIONING, SlotStatus.ALLOCATED);
    assertThatThrownBy(() -> service.requireClaimable("req-29a", SlotStatus.ALLOCATED))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
              assertThat(e.getMessage()).contains("PROVISIONING").contains("retry later");
            });

    seedSlot("req-29b", SlotStatus.PROVISIONED, null);
    assertThatThrownBy(() -> service.requireClaimable("req-29b", SlotStatus.ALLOCATED))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName(
      "probe*: disabled category -> 400 CATEGORY_DISABLED; enabled -> driver result passthrough")
  void probes_checkEnabledAndPassthrough() {
    SlotService disabledService =
        newService(
            new CategoryEnablement(
                new MockEnvironment(), LoopbackRepositories.categoryEnablementRepository()));
    SlotEntity slot = seedSlot("probe-30", SlotStatus.PROVISIONED, null);

    assertThatThrownBy(() -> disabledService.probeHealth(slot))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThatThrownBy(() -> disabledService.probeLogs(slot, 0, 10, null))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> disabledService.probeStats(slot))
        .isInstanceOf(BadRequestException.class);

    ProbeResult.HealthProbe health =
        new ProbeResult.HealthProbe("probe-30", SlotStatus.PROVISIONED, "green", Instant.now());
    when(driver.probeHealth(any(Slot.class))).thenReturn(health);
    assertThat(service.probeHealth(slot)).isSameAs(health);

    ProbeResult.LogsProbe logs = new ProbeResult.LogsProbe("probe-30", 0, 10, 0, List.of());
    when(driver.probeLogs(any(ShellRequest.class), anyInt(), anyInt(), any())).thenReturn(logs);
    assertThat(service.probeLogs(slot, 0, 10, null)).isSameAs(logs);

    ProbeResult.StatsProbe stats =
        new ProbeResult.StatsProbe("probe-30", 0L, "0b", java.util.Map.of());
    when(driver.probeStats(any(Slot.class))).thenReturn(stats);
    assertThat(service.probeStats(slot)).isSameAs(stats);
  }

  @Test
  @DisplayName("assembleAndPersistAllocating: null spec -> 400 SPEC_FIELD_INVALID")
  void assembleAndPersistAllocating_nullSpec_throwsBadRequest() {
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(null), OWNER_ID, null, PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName("assembleAndPersistAllocating: credential group username forwarded to placement")
  void assembleAndPersistAllocating_groupUsernameForwardedToPlacement() {
    when(driver.requiresInstances()).thenReturn(true);

    InstanceEntity placedEntity = new InstanceEntity();
    placedEntity.setCategory(CATEGORY);
    placedEntity.setName("placed");
    placedEntity.setEndpoint("http://placed:9000");
    when(instanceService.selectAndLock(any(), any(), eq("grp-user"), any(), any()))
        .thenReturn(new PlacedInstance(placedEntity, List.of("0"), false, false));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-cg", null);
    spec.setTimeoutSeconds(600);
    spec.setRequestedCredentials(new SlotCredentials("grp-user", "grp-pass", null));

    service.assembleAndPersistAllocating(
        new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);

    verify(instanceService)
        .selectAndLock(
            eq(CATEGORY), eq(null), eq("grp-user"), isNull(), eq(PlacementIdentity.PLATFORM));
  }

  @Test
  @DisplayName("assembleAndPersistAllocating: max-total reached -> 503 NO_CAPACITY")
  void assembleAndPersistAllocating_totalCapacityReached_throws503() {
    seedSlot("cap-1", SlotStatus.PROVISIONED, null);
    MockEnvironment env =
        new MockEnvironment().withProperty("kailash.slot." + CATEGORY + ".max-total", "1");
    SlotService capped =
        new SlotService(
            engineTestSpecModules(),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.of(snapshotPayloadStore),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            env,
            auditService,
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            absentRelayProvider(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-cap", null);
    spec.setTimeoutSeconds(600);

    assertThatThrownBy(
            () ->
                capped.assembleAndPersistAllocating(
                    new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getMessage()).contains("max-total limit"));
  }

  @Test
  @DisplayName(
      "claimProvisioning: 0-row claim (not ALLOCATED) -> requireClaimable 409 STATE_CONFLICT")
  void claimProvisioning_zeroRowClaim_conflict() {
    SlotEntity slot = seedSlot("claim-p", SlotStatus.PROVISIONED, null);

    assertThatThrownBy(() -> service.claimProvisioning(slot, null))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName("requireClaimable: missing row -> 404")
  void requireClaimable_missingRow_404() {
    assertThatThrownBy(() -> service.requireClaimable("no-such-slot", SlotStatus.ALLOCATED))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  @DisplayName("claimRelease: transitional row -> 0-row claim -> 409 SLOT_TRANSITIONAL")
  void claimRelease_transitionalRow_zeroRowClaim() {
    SlotEntity slot = seedSlot("claim-r", SlotStatus.RELEASING, SlotStatus.ALLOCATED);

    assertThatThrownBy(() -> service.claimRelease(slot))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));
  }

  @Test
  @DisplayName("claimSnapshotting: 0-row claim -> requireClaimable 409 STATE_CONFLICT")
  void claimSnapshotting_zeroRowClaim_conflict() {
    seedSlot("claim-s", SlotStatus.PROVISIONED, null);
    SlotEntity stale = seedSlot("claim-s-dup", SlotStatus.ALLOCATED, null);
    stale.setSlotId("claim-s");

    assertThatThrownBy(() -> service.claimSnapshotting(stale, true))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName("finalize/reconcile legs: unexpected row status -> IllegalStateException")
  void finalizeLegs_unexpectedStatus_failFast() {
    seedSlot("fin-p", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.finalizeProvision("fin-p", null, 0L))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected PROVISIONING");

    seedSlot("fin-r", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.finalizeRelease("fin-r", TriggerSource.API, 0L))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected RELEASING");

    seedSlot("fin-s", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.finalizeSnapshot("fin-s", "snap-x", "ref", null, 0L))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected SNAPSHOTTING");

    seedSlot("fin-rr", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.finalizeRestore("fin-rr", "snap-x", 0L))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected RESTORING");

    seedSlot("rec-p", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.reconcileProvisioning("rec-p"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected PROVISIONING");

    seedSlot("rec-s", SlotStatus.ALLOCATED, null);
    assertThatThrownBy(() -> service.reconcileSnapshotting("rec-s"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expected SNAPSHOTTING");
  }
}
