/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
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
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.ServiceTestStubs;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Instant;
import java.util.List;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeProvisionFailureTest {

  private static final String CATEGORY = "engine-test";

  private SlotRepository slotStore;
  private SlotDriver driver;
  private SlotFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSeedSpec.class).build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "test-root", UserRole.ROOT);
    slotStore = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);

    InstanceService instanceService = mock(InstanceService.class);
    when(instanceService.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "facade-it-instance"));
    when(instanceService.findInstance(CATEGORY, "facade-it-instance"))
        .thenReturn(
            java.util.Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "facade-it-instance")));
    SlotService service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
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
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            noRelay(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
    AtomicReference<SlotFacade> self = new AtomicReference<>();
    facade =
        new SlotFacade(
            service,
            instanceService,
            new SlotWaitProperties(),
            d -> {},
            self::get,
            org.mockito.Mockito.mock(KailashMetrics.class),
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    self.set(facade);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void provisionCleanupFailureDoesNotMaskOriginalProvisionFailure() {
    String slotId = seedAllocatedSlot("provision-cleanup-fail");
    IllegalStateException provisionFailure = new IllegalStateException("provision failed");
    doThrow(provisionFailure).when(driver).provision(any(), any());
    doThrow(new IllegalStateException("cleanup failed")).when(driver).deprovision(any());

    assertThatThrownBy(
            () -> facade.provision(slotId, new ProvisionRequest(new EngineTestSeedSpec(false))))
        .isSameAs(provisionFailure);
    assertThat(slotStore.findById(slotId).orElseThrow().getStatus()).isEqualTo(SlotStatus.FAILED);
  }

  @Test
  @DisplayName(
      "provision driver failure: original exception rethrown as-is + slot marked FAILED (fail leg transaction)")
  void provision_driverFailure_marksFailedAndRethrowsOriginal() {
    String slotId = seedAllocatedSlot("provision-fail-1");
    IllegalStateException infraDown = new IllegalStateException("infra-down");
    doThrow(infraDown).when(driver).provision(any(), any());

    assertThatThrownBy(
            () -> facade.provision(slotId, new ProvisionRequest(new EngineTestSeedSpec(false))))
        .isSameAs(infraDown);

    assertThat(slotStore.findById(slotId))
        .as("FAILED must be committed by the fail leg transaction")
        .isPresent()
        .satisfies(slot -> assertThat(slot.get().getStatus()).isEqualTo(SlotStatus.FAILED));

    verify(driver).deprovision(argThat(s -> s != null && slotId.equals(s.slotId())));
  }

  @Test
  @DisplayName(
      "provision on PROVISIONED slot: 409 propagates as-is, status stays PROVISIONED (no FAILED marking)")
  void provision_stateConflict_doesNotMarkFailed() {
    String slotId = seedAllocatedSlot("provision-conflict-1");
    SlotEntity slot = slotStore.findById(slotId).orElseThrow();
    slot.setStatus(SlotStatus.PROVISIONED);
    slotStore.save(slot);

    assertThatThrownBy(
            () -> facade.provision(slotId, new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOf(ConflictException.class);

    assertThat(slotStore.findById(slotId).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName("provision on non-existent slot: 404 propagates, nothing to mark")
  void provision_nonExistentSlot_throwsNotFound() {
    assertThatThrownBy(
            () ->
                facade.provision("nonexistent", new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOf(NotFoundException.class);
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName("provision as non-owner USER: 403 propagates, no FAILED marking, driver not touched")
  void provision_nonOwnerUser_forbiddenWithoutMarking() {
    String slotId = seedAllocatedSlot("provision-authz-1");
    SlotEntity slot = slotStore.findById(slotId).orElseThrow();
    slot.setOwner("u3");
    slotStore.save(slot);
    AuthContext.set("2", "alice", UserRole.USER);

    assertThatThrownBy(
            () -> facade.provision(slotId, new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOf(ForbiddenException.class);

    assertThat(slotStore.findById(slotId).orElseThrow().getStatus())
        .as("a failed precondition does not go through the FAILED chain")
        .isEqualTo(SlotStatus.ALLOCATED);

    verify(driver, never()).provision( any(), any());

  }

  private String seedAllocatedSlot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(CATEGORY);
    slot.setResourceName("idx-" + slotId);
    slot.setSpec(new EngineTestSlotSpec("idx-" + slotId, null));
    slot.setStatus(SlotStatus.ALLOCATED);
    slot.setCreatedAt(Instant.now());
    slotStore.save(slot);
    return slotId;
  }

  private AcquireRequest acquireWithSeed(String slotId) {
    EngineTestSlotSpec spec =
        new EngineTestSlotSpec("res-" + slotId, new EngineTestSeedSpec(false));
    spec.setTimeoutSeconds(600);
    return new AcquireRequest(spec);
  }

  @Test
  void acquire_independentProvisionFailure_abortsWithCleanup() {
    IllegalStateException seedBoom = new IllegalStateException("seed boom");
    doThrow(seedBoom).when(driver).provision(any(), any());
    org.mockito.Mockito.when(driver.acquire(any()))
        .thenReturn(
            new com.wxcount.kailash.sdk.driver.AcquireResult(
                new com.wxcount.kailash.sdk.dto.SlotCredentials("u1", "p1", null), "res-ok"));

    assertThatThrownBy(() -> facade.acquire(acquireWithSeed("x1")))
        .isInstanceOf(IllegalStateException.class)
        .isSameAs(seedBoom);

    ArgumentCaptor<ShellRequest> abort = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(abort.capture());
    assertThat(slotStore.findById(abort.getValue().slotId()))
        .as("abort removes the ALLOCATING row (engine-generated slot id)")
        .isEmpty();
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }
}
