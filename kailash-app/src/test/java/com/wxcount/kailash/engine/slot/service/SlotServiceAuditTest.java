/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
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
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotServiceAuditTest {

  private static final String CATEGORY = "engine-test";

  @Mock SlotRepository slotRepository;
  @Mock SnapshotRepository snapshotRepository;
  @Mock CategoryEnablement enablement;
  @Mock SlotTimeoutProperties timeoutProperties;
  @Mock InstanceService instanceService;
  @Mock InstanceRepository instanceRepository;
  @Mock AgentRepository agentRepository;
  @Mock Environment environment;
  @Mock AuditService auditService;
  @Mock ObjectProvider<RelayLifecycle> relayLifecycleProvider;
  @Mock SlotDriver driver;

  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @BeforeEach
  void setUp() {
    AuthContext.set("7", "it-runner", UserRole.USER);
    lenient().when(timeoutProperties.getMaxTimeout()).thenReturn(Duration.ofHours(24));

    lenient()
        .when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "it-instance"));
    lenient()
        .when(instanceService.supportedVersionsOf(CATEGORY))
        .thenReturn(Optional.of(List.of()));

    lenient()
        .when(instanceService.findInstance(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "it-instance")));

    lenient().when(enablement.isEnabled(CATEGORY)).thenReturn(true);

    lenient()
        .when(slotRepository.claimTransition(anyString(), any(), any(), any(Instant.class)))
        .thenReturn(1);

    lenient()
        .when(slotRepository.claimRelease(anyString(), any(), any(), any(Instant.class)))
        .thenReturn(1);
    service =
        new SlotService(
            engineTestSpecModules(),
            slotRepository,
            snapshotRepository,
            SnapshotStoreProviders.empty(),
            enablement,
            timeoutProperties,
            instanceService,
            instanceRepository,
            ServiceTestStubs.credentialGroupRepository(),
            environment,
            auditService,
            mock(AgentOperationService.class),
            agentRepository,
            relayLifecycleProvider,
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
  }

  private static SpecModuleRegistry engineTestSpecModules() {
    return new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void acquire_success_recordsAcquireEvent() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));

    AtomicReference<SlotEntity> persisted = new AtomicReference<>();
    when(slotRepository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              persisted.set(inv.getArgument(0));
              return inv.getArgument(0);
            });
    when(slotRepository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(persisted.get()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(3600);

    SlotEntity result = acquire(new AcquireRequest(spec), "u7");

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.slotId()).isEqualTo(result.getSlotId());
    assertThat(rec.category()).isEqualTo(CATEGORY);
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertDurationBounded(rec);
    assertThat(rec.resourceName()).isEqualTo("idx-1");

    assertThat(rec.callerApp()).isNull();
    assertThat(rec.callerRun()).isNull();
    assertThat(rec.detailJson())
        .contains("\"category\":\"engine-test\"")
        .contains("\"timeoutSeconds\":3600")
        .contains("\"expiresAt\":")
        .doesNotContain("resultingStatus");
  }

  @Test
  void acquire_withRequestedCredentials_redactsPasswordAndTokenInAuditDetail() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    AtomicReference<SlotEntity> persisted = new AtomicReference<>();
    when(slotRepository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              persisted.set(inv.getArgument(0));
              return inv.getArgument(0);
            });
    when(slotRepository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(persisted.get()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-cred", null);
    spec.setTimeoutSeconds(3600);
    spec.setRequestedCredentials(new SlotCredentials("team-group", "SuperSecretPass!", null));

    acquire(new AcquireRequest(spec), "u7");

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.detailJson()).doesNotContain("SuperSecretPass!");
    JsonNode rc =
        KailashMetaJson.mapper()
            .readTree(rec.detailJson())
            .path("spec")
            .path("requestedCredentials");
    assertThat(rc.path("username").asText()).isEqualTo("team-group");
    assertThat(rc.path("password").asText()).isEqualTo("***");
    assertThat(rc.path("token").asText()).isEqualTo("***");
  }

  @Test
  void acquire_success_passesCallerColumnsFromSpec() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    AtomicReference<SlotEntity> persisted = new AtomicReference<>();
    when(slotRepository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              persisted.set(inv.getArgument(0));
              return inv.getArgument(0);
            });
    when(slotRepository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(persisted.get()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-caller", null);
    spec.setTimeoutSeconds(3600);
    spec.setCallerApp("qc-e2e");
    spec.setCallerRun("run-42");

    SlotEntity result = acquire(new AcquireRequest(spec), "u7");

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.slotId()).isEqualTo(result.getSlotId());
    assertThat(rec.callerApp()).isEqualTo("qc-e2e");
    assertThat(rec.callerRun()).isEqualTo("run-42");
  }

  @Test
  void acquire_withSnapshot_recordsSnapshotIdInDetail() {
    when(driver.acquireWithSnapshot(any(ShellRequest.class), any(), eq("snap-ref-x")))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    AtomicReference<SlotEntity> persisted = new AtomicReference<>();
    when(slotRepository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              persisted.set(inv.getArgument(0));
              return inv.getArgument(0);
            });
    when(slotRepository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(persisted.get()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(3600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec, "snap-1", WhenFull.FAIL_FAST),
            "u7",
            null,
            PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, "snap-ref-x");
    service.finalizeAcquire(
        slot.getSlotId(),
        out,
        true,
        "snap-1",
        System.currentTimeMillis(),
        PlacementIdentity.PLATFORM);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.detailJson()).contains("\"snapshotId\":\"snap-1\"");
  }

  @Test
  void acquire_success_recordsAttributionColumns_tenantAgentPool() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    stubPersistedRowFeedback();
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-bob")));
    when(agentRepository.findById("agent-bob"))
        .thenReturn(Optional.of(agentRow("agent-bob", "TENANT")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-attr", null);
    spec.setTimeoutSeconds(600);
    PlacementIdentity tenant = new PlacementIdentity("tenant-a", null);

    SlotEntity slot =
        service.assembleAndPersistAllocating(new AcquireRequest(spec), "u7", null, tenant);
    AcquireResult out = service.driverAcquire(slot, null);
    service.finalizeAcquire(slot.getSlotId(), out, false, null, System.currentTimeMillis(), tenant);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(rec.ownerUserId()).isEqualTo("u7");
    assertThat(rec.tenantId()).isEqualTo("tenant-a");
    assertThat(rec.agentId()).isEqualTo("agent-bob");
    assertThat(rec.executionPool()).isEqualTo("TENANT");
  }

  @Test
  void acquire_success_embeddedAgent_executionPoolIdentifiedByConventionalValue() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-embedded")));
    stubPersistedRowFeedback();

    lenient()
        .when(agentRepository.findById("agent-embedded"))
        .thenReturn(Optional.of(agentRow("agent-embedded", "TENANT")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-emb", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), "u7", null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);
    service.finalizeAcquire(
        slot.getSlotId(), out, false, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.agentId()).isEqualTo("agent-embedded");
    assertThat(rec.executionPool()).isEqualTo("EMBEDDED");
  }

  @Test
  void acquire_success_providerAgent_executionPoolReadFromAgentRow() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    stubPersistedRowFeedback();
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-prov")));
    when(agentRepository.findById("agent-prov"))
        .thenReturn(Optional.of(agentRow("agent-prov", "PROVIDER")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-prv", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), "u7", null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);
    service.finalizeAcquire(
        slot.getSlotId(), out, false, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.agentId()).isEqualTo("agent-prov");
    assertThat(rec.executionPool()).isEqualTo("PROVIDER");
  }

  @Test
  void acquire_success_dirtyPoolValue_executionPoolFallsNull() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    stubPersistedRowFeedback();
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-dirty")));
    when(agentRepository.findById("agent-dirty"))
        .thenReturn(Optional.of(agentRow("agent-dirty", "DIRTY")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-dirty", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), "u7", null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);
    service.finalizeAcquire(
        slot.getSlotId(), out, false, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.agentId()).isEqualTo("agent-dirty");
    assertThat(rec.executionPool()).isNull();
  }

  @Test
  void acquire_success_instanceRowMissing_agentColumnsFallNull() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    stubPersistedRowFeedback();

    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-gone", null);
    spec.setTimeoutSeconds(600);

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), "u7", null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);
    service.finalizeAcquire(
        slot.getSlotId(), out, false, null, System.currentTimeMillis(), PlacementIdentity.PLATFORM);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.agentId()).isNull();
    assertThat(rec.executionPool()).isNull();
  }

  @Test
  void acquire_providerFallback_recordsAttributionColumns() {
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-bob")));
    when(agentRepository.findById("agent-bob"))
        .thenReturn(Optional.of(agentRow("agent-bob", "PROVIDER")));

    when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(
            new PlacedInstance(
                ServiceTestStubs.instanceRow(CATEGORY, "it-instance"), List.of(), true, false));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-fb", null);
    spec.setTimeoutSeconds(600);

    service.assembleAndPersistAllocating(
        new AcquireRequest(spec), "u7", null, new PlacementIdentity("tenant-a", null));

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.TENANT_FALLBACK_PROVIDER);
    assertThat(rec.ownerUserId()).isEqualTo("u7");
    assertThat(rec.tenantId()).isEqualTo("tenant-a");
    assertThat(rec.agentId()).isEqualTo("agent-bob");
    assertThat(rec.executionPool()).isEqualTo("PROVIDER");
  }

  @Test
  void acquire_driverRuntimeException_recordsFailureWithResultingStatus() {
    stubPersistedRowFeedback();
    when(driver.acquire(any(ShellRequest.class))).thenThrow(new IllegalStateException("boom"));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), "u7"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("boom");

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.slotId()).isNotNull();
    assertThat(rec.category()).isEqualTo(CATEGORY);
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.failureReason()).contains("boom");
    assertDurationBounded(rec);

    assertThat(rec.detailJson()).doesNotContain("resultingStatus");

    verify(slotRepository, never()).save(argThat(s -> s.getStatus() == SlotStatus.FAILED));
  }

  @Test
  void acquire_driverBadRequest_recordsFailureWithoutSlotRow() {
    stubPersistedRowFeedback();
    when(driver.acquire(any(ShellRequest.class)))
        .thenThrow(new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "bad spec"));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), "u7"))
        .isInstanceOf(BadRequestException.class);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.ACQUIRE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.slotId()).isNotNull();
    assertThat(rec.failureReason()).contains("bad spec");
    assertDurationBounded(rec);
    assertThat(rec.detailJson()).doesNotContain("resultingStatus");

    ArgumentCaptor<String> deleted = ArgumentCaptor.forClass(String.class);
    verify(slotRepository).deleteById(deleted.capture());
    assertThat(deleted.getValue()).isEqualTo(rec.slotId());
    verify(slotRepository, never()).save(argThat(s -> s.getStatus() == SlotStatus.FAILED));
  }

  @Test
  void acquire_unknownCategoryBadRequest_notRecorded() {

    SlotService unknownCategoryService =
        new SlotService(
            new SpecModuleRegistry(List.of()),
            slotRepository,
            snapshotRepository,
            SnapshotStoreProviders.empty(),
            enablement,
            timeoutProperties,
            instanceService,
            instanceRepository,
            ServiceTestStubs.credentialGroupRepository(),
            environment,
            auditService,
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            relayLifecycleProvider,
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);

    assertThatThrownBy(
            () ->
                unknownCategoryService.assembleAndPersistAllocating(
                    new AcquireRequest(spec), "u7", null, PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class);

    verify(auditService, never()).record( any());

  }

  @Test
  void provision_success_recordsProvisionEvent() {
    SlotEntity slot = allocatedSlot("slot-1");

    provision(slot, new ProvisionRequest(new EngineTestSeedSpec(false)));

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.PROVISION);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.slotId()).isEqualTo("slot-1");
    assertThat(rec.category()).isEqualTo(CATEGORY);
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertDurationBounded(rec);
    assertThat(rec.detailJson())
        .contains("\"seedCategory\":\"engine-test\"")
        .contains("\"empty\":false")
        .doesNotContain("resultingStatus");
  }

  @Test
  void provision_detailJson_emptyFlagMatrix() {
    provision(allocatedSlot("slot-seed-null"), null);
    provision(allocatedSlot("slot-seed-empty"), new ProvisionRequest(new EngineTestSeedSpec(true)));
    provision(
        allocatedSlot("slot-seed-nonempty"), new ProvisionRequest(new EngineTestSeedSpec(false)));

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(3)).record(captor.capture());
    List<AuditEventRecord> recs = captor.getAllValues();

    assertThat(recs.get(0).detailJson()).contains("\"empty\":true");

    assertThat(recs.get(1).detailJson()).contains("\"empty\":true");
    assertThat(recs.get(2).detailJson()).contains("\"empty\":false");
  }

  @Test
  void provision_driverFailure_recordsFailureWithResultingStatus() {
    SlotEntity slot = allocatedSlot("slot-1");
    RuntimeException seedBoom = new RuntimeException("seed-boom");
    doThrow(seedBoom).when(driver).provision(any(SeedRequest.class), any());

    assertThatThrownBy(() -> provision(slot, new ProvisionRequest(new EngineTestSeedSpec(false))))
        .isSameAs(seedBoom);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.PROVISION);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.failureReason()).contains("seed-boom");
    assertDurationBounded(rec);

    assertThat(rec.detailJson()).contains("\"resultingStatus\":\"FAILED\"");
  }

  @Test
  void release_success_recordsReleaseWithLifetime() {
    SlotEntity slot = allocatedSlot("slot-1");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now().minus(Duration.ofHours(1)));
    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofHours(2)));
    when(slotRepository.findBySlotIdForUpdate("slot-1")).thenReturn(Optional.of(slot));

    release("slot-1", TriggerSource.SWEEPER);

    verify(snapshotRepository).findBySlotId("slot-1");

    verify(snapshotRepository, never()).deleteById( anyString());

    verify(slotRepository).deleteById("slot-1");
    verify(slotRepository).flush();
    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.RELEASE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.slotId()).isEqualTo("slot-1");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
    assertThat(rec.operator()).isEqualTo("system");

    assertThat(rec.ownerUserId()).isEqualTo("u7");
    assertDurationBounded(rec);
    assertThat(rec.slotLifetimeMs()).isBetween(3_500_000L, 3_700_000L);

    assertThat(rec.detailJson()).contains("\"expiresAt\":");
  }

  @Test
  void release_rootOperatorOnOthersSlot_attributionStaysWithHolder() {
    AuthContext.set("1", "root-admin", UserRole.ROOT);
    SlotEntity slot = allocatedSlot("slot-rootop");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now().minus(Duration.ofHours(1)));
    slot.setTenantId("tenant-a");
    slot.setInstanceName("it-instance");
    when(slotRepository.findBySlotIdForUpdate("slot-rootop")).thenReturn(Optional.of(slot));
    when(instanceService.findOrigin(CATEGORY, "it-instance"))
        .thenReturn(Optional.of(new InstanceService.InstanceOrigin("agent-bob")));
    when(agentRepository.findById("agent-bob"))
        .thenReturn(Optional.of(agentRow("agent-bob", "TENANT")));

    release("slot-rootop", TriggerSource.API);

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.RELEASE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);

    assertThat(rec.ownerUserId()).isEqualTo("u7");
    assertThat(rec.tenantId()).isEqualTo("tenant-a");
    assertThat(rec.agentId()).isEqualTo("agent-bob");
    assertThat(rec.executionPool()).isEqualTo("TENANT");

    assertThat(rec.operator()).isEqualTo("root-admin");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertDurationBounded(rec);
  }

  @Test
  void release_deprovisionFailure_recordsFailureAndKeepsSlot() {
    SlotEntity slot = allocatedSlot("slot-1");
    slot.setStatus(SlotStatus.FAILED);
    doThrow(new IllegalStateException("cleanup-failed"))
        .when(driver)
        .deprovision(any(ShellRequest.class));
    when(slotRepository.findBySlotIdForUpdate("slot-1")).thenReturn(Optional.of(slot));

    assertThatThrownBy(() -> release("slot-1", TriggerSource.API))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("cleanup-failed");

    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.RELEASE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(rec.failureReason()).contains("cleanup-failed");
    assertDurationBounded(rec);

    verify(slotRepository, never()).deleteById( anyString());

  }

  @Test
  void snapshot_success_recordsSnapshotCreate() {
    SlotEntity slot = allocatedSlot("slot-1");
    when(driver.snapshot(any(ShellRequest.class))).thenReturn("s3://ref-1");

    List<String> savedRefs = new ArrayList<>();
    when(snapshotRepository.save(any(SnapshotEntity.class)))
        .thenAnswer(
            invocation -> {
              savedRefs.add(((SnapshotEntity) invocation.getArgument(0)).getSnapshotRef());
              return invocation.getArgument(0);
            });

    SnapshotEntity snap = snapshot(slot);

    verify(snapshotRepository, times(2))
        .save(
            argThat(
                (SnapshotEntity s) ->
                    "slot-1".equals(s.getSlotId())
                        && s.getSnapshotId() != null
                        && s.getSnapshotId().startsWith("snap-")));

    assertThat(savedRefs).containsExactly(null, "s3://ref-1");

    assertThat(snap.getSnapshotId()).startsWith("snap-");
    assertThat(snap.getSlotId()).isEqualTo("slot-1");
    assertThat(snap.getSnapshotRef()).isEqualTo("s3://ref-1");
    assertThat(snap.getCreatedAt()).isNotNull();

    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slot.getPrevStatus()).isNull();
    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.slotId()).isEqualTo("slot-1");
    assertThat(rec.snapshotId()).isEqualTo(snap.getSnapshotId());
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertDurationBounded(rec);
    assertThat(rec.detailJson()).contains("s3://ref-1");
  }

  @Test
  void snapshot_driverFailure_recordsFailure() {
    SlotEntity slot = allocatedSlot("slot-1");
    when(driver.snapshot(any(ShellRequest.class)))
        .thenThrow(new IllegalStateException("snap-boom"));

    assertThatThrownBy(() -> snapshot(slot))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("snap-boom");

    ArgumentCaptor<SnapshotEntity> saved = ArgumentCaptor.forClass(SnapshotEntity.class);
    verify(snapshotRepository).save(saved.capture());
    assertThat(saved.getValue().getSnapshotRef()).isNull();
    verify(snapshotRepository).deleteById(saved.getValue().getSnapshotId());

    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slot.getPrevStatus()).isNull();
    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_CREATE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.failureReason()).contains("snap-boom");
    assertDurationBounded(rec);
  }

  @Test
  void restore_success_recordsSnapshotRestore() {
    SlotEntity slot = allocatedSlot("slot-1");
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-1");
    snap.setSlotId("slot-1");
    snap.setSnapshotRef("s3://ref-1");

    restore(slot, snap);

    verify(driver).restoreSameNamespace(any(ShellRequest.class), eq("s3://ref-1"));
    verify(driver).restoreSameNamespace(any(SeedRequest.class), eq("s3://ref-1"));

    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slot.getPrevStatus()).isNull();
    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_RESTORE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.snapshotId()).isEqualTo("snap-1");
    assertThat(rec.slotId()).isEqualTo("slot-1");
    assertDurationBounded(rec);
    assertThat(rec.detailJson()).contains("s3://ref-1");
  }

  @Test
  void restore_driverFailure_recordsFailure() {
    SlotEntity slot = allocatedSlot("slot-1");
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-1");
    snap.setSlotId("slot-1");
    snap.setSnapshotRef("s3://ref-1");

    doThrow(new IllegalStateException("restore-boom"))
        .when(driver)
        .restoreSameNamespace(any(ShellRequest.class), any());

    assertThatThrownBy(() -> restore(slot, snap))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("restore-boom");

    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slot.getPrevStatus()).isNull();
    AuditEventRecord rec = captureSingleRecord();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_RESTORE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(rec.snapshotId()).isEqualTo("snap-1");
    assertThat(rec.failureReason()).contains("restore-boom");
    assertDurationBounded(rec);
  }

  @Test
  void deleteSnapshot_explicit_recordsSingleSnapshotDelete() {
    SnapshotEntity snap =
        snapshotRow(
            "snap-del-1",
            "slot-1",
            "redis",
            "u7",
            "tenant-a",
            "agent-bob",
            42L,
            false,
            "redis-snap-ref");
    when(agentRepository.findById("agent-bob"))
        .thenReturn(Optional.of(agentRow("agent-bob", "TENANT")));

    service.deleteSnapshot(snap, false, TriggerSource.API);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(1)).record(captor.capture());
    AuditEventRecord rec = captor.getValue();
    assertThat(rec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_DELETE);
    assertThat(rec.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(rec.snapshotId()).isEqualTo("snap-del-1");
    assertThat(rec.slotId()).isEqualTo("slot-1");
    assertThat(rec.category()).isEqualTo("redis");
    assertThat(rec.operator()).isEqualTo("it-runner");
    assertThat(rec.ownerUserId()).isEqualTo("u7");
    assertThat(rec.tenantId()).isEqualTo("tenant-a");
    assertThat(rec.agentId()).isEqualTo("agent-bob");
    assertThat(rec.executionPool()).isEqualTo("TENANT");
    assertThat(rec.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(rec.detailJson())
        .contains("\"sizeBytes\":42")
        .contains("\"autoDeleteOnRelease\":false")
        .contains("\"cascade\":false")
        .contains("\"snapshotRef\":\"redis-snap-ref\"");
    verify(snapshotRepository).deleteById("snap-del-1");
  }

  @Test
  void release_sweeperCascadesAutoDeleteSnapshots_deletesRecordedWithSweeperSource() {
    SlotEntity slot = allocatedSlot("slot-cas");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now().minus(Duration.ofHours(1)));
    slot.setTenantId("tenant-a");
    when(slotRepository.findBySlotIdForUpdate("slot-cas")).thenReturn(Optional.of(slot));
    SnapshotEntity baseline =
        snapshotRow(
            "snap-cas-1", "slot-cas", CATEGORY, "u7", "tenant-a", null, 7L, true, "ref-cas-1");
    SnapshotEntity template =
        snapshotRow(
            "snap-cas-2", "slot-cas", CATEGORY, "u7", "tenant-a", null, 9L, false, "ref-cas-2");
    when(snapshotRepository.findBySlotId("slot-cas")).thenReturn(List.of(baseline, template));

    release("slot-cas", TriggerSource.SWEEPER);

    verify(snapshotRepository).deleteById("snap-cas-1");

    verify(snapshotRepository, never()).deleteById( eq("snap-cas-2"));

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(2)).record(captor.capture());
    AuditEventRecord deleteRec = captor.getAllValues().get(0);
    assertThat(deleteRec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_DELETE);
    assertThat(deleteRec.snapshotId()).isEqualTo("snap-cas-1");
    assertThat(deleteRec.slotId()).isEqualTo("slot-cas");
    assertThat(deleteRec.ownerUserId()).isEqualTo("u7");
    assertThat(deleteRec.tenantId()).isEqualTo("tenant-a");

    assertThat(deleteRec.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
    assertThat(deleteRec.operator()).isEqualTo("system");
    assertThat(deleteRec.detailJson()).contains("\"cascade\":true");
    assertThat(captor.getAllValues().get(1).eventType()).isEqualTo(AuditEventType.RELEASE);
  }

  @Test
  void release_apiCascadesAutoDeleteSnapshots_deletesRecordedWithApiSource() {
    SlotEntity slot = allocatedSlot("slot-cas-api");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now());
    when(slotRepository.findBySlotIdForUpdate("slot-cas-api")).thenReturn(Optional.of(slot));
    SnapshotEntity baseline =
        snapshotRow(
            "snap-cas-3", "slot-cas-api", CATEGORY, "u7", null, null, null, true, "ref-cas-3");
    when(snapshotRepository.findBySlotId("slot-cas-api")).thenReturn(List.of(baseline));

    release("slot-cas-api", TriggerSource.API);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(2)).record(captor.capture());
    AuditEventRecord deleteRec = captor.getAllValues().get(0);
    assertThat(deleteRec.eventType()).isEqualTo(AuditEventType.SNAPSHOT_DELETE);
    assertThat(deleteRec.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(deleteRec.operator()).isEqualTo("it-runner");
    assertThat(deleteRec.detailJson()).contains("\"cascade\":true");
  }

  @Test
  void release_templateSnapshotOnly_notDeletedAndNotRecorded() {
    SlotEntity slot = allocatedSlot("slot-tpl");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now());
    when(slotRepository.findBySlotIdForUpdate("slot-tpl")).thenReturn(Optional.of(slot));
    SnapshotEntity template =
        snapshotRow("snap-tpl-1", "slot-tpl", CATEGORY, "u7", null, null, null, false, "ref-tpl-1");
    when(snapshotRepository.findBySlotId("slot-tpl")).thenReturn(List.of(template));

    release("slot-tpl", TriggerSource.API);

    verify(snapshotRepository, never()).deleteById( anyString());

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(1)).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.RELEASE);
  }

  private AuditEventRecord captureSingleRecord() {
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    return captor.getValue();
  }

  private void stubPersistedRowFeedback() {
    AtomicReference<SlotEntity> persisted = new AtomicReference<>();
    when(slotRepository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              persisted.set(inv.getArgument(0));
              return inv.getArgument(0);
            });
    when(slotRepository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(persisted.get()));
  }

  private SlotEntity acquire(AcquireRequest request, String owner) {
    SlotEntity slot =
        service.assembleAndPersistAllocating(request, owner, null, PlacementIdentity.PLATFORM);
    try {
      AcquireResult out = service.driverAcquire(slot, null);
      SeedSpec seed = request.spec().seed();
      return service.finalizeAcquire(
          slot.getSlotId(),
          out,
          seed != null && !seed.isEmpty(),
          null,
          System.currentTimeMillis(),
          PlacementIdentity.PLATFORM);
    } catch (RuntimeException e) {
      service.abortAcquire(slot, e, System.currentTimeMillis(), true);
      throw e;
    }
  }

  private void provision(SlotEntity slot, ProvisionRequest request) {
    long startMillis = System.currentTimeMillis();
    service.claimProvisioning(slot, request);
    slot.setStatus(SlotStatus.PROVISIONING);
    when(slotRepository.findBySlotIdForUpdate(slot.getSlotId())).thenReturn(Optional.of(slot));
    SeedSpec seed = request == null ? null : request.spec();
    try {
      service.driverProvision(slot, seed);
    } catch (RuntimeException e) {
      service.failProvision(slot, seed, e, startMillis);
      throw e;
    }
    service.finalizeProvision(slot.getSlotId(), seed, startMillis);
  }

  private void release(String slotId, TriggerSource triggerSource) {
    long startMillis = System.currentTimeMillis();
    SlotEntity slot = slotRepository.findBySlotIdForUpdate(slotId).orElseThrow();
    service.claimRelease(slot);
    slot.setPrevStatus(slot.getStatus());
    slot.setStatus(SlotStatus.RELEASING);
    service.closeRelayBridge(slotId, triggerSource);
    try {
      service.driverDeprovision(slot);
    } catch (RuntimeException e) {
      service.revertRelease(slotId, e, triggerSource, startMillis);
      throw e;
    }
    service.finalizeRelease(slotId, triggerSource, startMillis);
  }

  private SnapshotEntity snapshot(SlotEntity slot) {
    long startMillis = System.currentTimeMillis();
    SnapshotEntity pending = service.claimSnapshotting(slot, true);
    slot.setPrevStatus(slot.getStatus());
    slot.setStatus(SlotStatus.SNAPSHOTTING);
    when(slotRepository.findBySlotIdForUpdate(slot.getSlotId())).thenReturn(Optional.of(slot));

    lenient()
        .when(snapshotRepository.findById(pending.getSnapshotId()))
        .thenReturn(Optional.of(pending));
    SlotService.SnapshotOutcome outcome;
    try {
      outcome = service.driverSnapshot(slot);
    } catch (RuntimeException e) {
      service.abortSnapshot(slot.getSlotId(), pending.getSnapshotId(), e, startMillis);
      throw e;
    }
    return service.finalizeSnapshot(
        slot.getSlotId(), pending.getSnapshotId(), outcome.ref(), outcome.sizeBytes(), startMillis);
  }

  private void restore(SlotEntity slot, SnapshotEntity snap) {
    long startMillis = System.currentTimeMillis();
    service.claimRestoring(slot);
    slot.setPrevStatus(slot.getStatus());
    slot.setStatus(SlotStatus.RESTORING);
    when(slotRepository.findBySlotIdForUpdate(slot.getSlotId())).thenReturn(Optional.of(slot));

    lenient().when(snapshotRepository.findById(snap.getSnapshotId())).thenReturn(Optional.of(snap));
    try {
      service.driverRestore(slot, snap.getSnapshotRef());
    } catch (RuntimeException e) {
      service.revertRestore(slot.getSlotId(), snap.getSnapshotId(), e, startMillis);
      throw e;
    }
    service.finalizeRestore(slot.getSlotId(), snap.getSnapshotId(), startMillis);
  }

  private static void assertDurationBounded(AuditEventRecord rec) {
    assertThat(rec.durationMs()).isBetween(0L, 60_000L);
  }

  private SlotEntity allocatedSlot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(CATEGORY);
    slot.setResourceName("idx-1");
    slot.setSpec(new EngineTestSlotSpec("idx-1", null));
    slot.setStatus(SlotStatus.ALLOCATED);
    slot.setCreatedAt(Instant.now());
    slot.setOwner("u7");
    return slot;
  }

  private static AgentEntity agentRow(String agentId, String pool) {
    AgentEntity agent = new AgentEntity();
    agent.setAgentId(agentId);
    agent.setPool(pool);
    return agent;
  }

  private static SnapshotEntity snapshotRow(
      String snapshotId,
      String slotId,
      String category,
      String owner,
      String tenantId,
      String agentId,
      Long sizeBytes,
      boolean autoDeleteOnRelease,
      String snapshotRef) {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(snapshotId);
    snap.setSlotId(slotId);
    snap.setCategory(category);
    snap.setOwner(owner);
    snap.setTenantId(tenantId);
    snap.setAgentId(agentId);
    snap.setSizeBytes(sizeBytes);
    snap.setAutoDeleteOnRelease(autoDeleteOnRelease);
    snap.setSnapshotRef(snapshotRef);
    snap.setCreatedAt(Instant.now());
    return snap;
  }
}
