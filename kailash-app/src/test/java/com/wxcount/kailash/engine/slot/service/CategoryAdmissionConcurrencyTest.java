/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.facade.CategoryFacade;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CategoryAdmissionConcurrencyTest {

  private static final String CATEGORY = "engine-test";

  private static final String OWNER_ID = "u1";

  private CategoryEnablement enablement;
  private SlotRepository slotStore;
  private InstanceRepository instanceStore;
  private SlotDriver driver;
  private SlotService service;
  private CategoryFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "root", UserRole.ROOT);
    enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());
    slotStore = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    instanceStore = LoopbackRepositories.instanceRepository();
    InstanceService instanceService =
        new InstanceService(
            instanceStore,
            engineTestSpecModules(),
            slotStore,
            StubPlacementInputs.lenientPoolRepository(),
            ServiceTestStubs.credentialGroupRepository(),
            enablement,
            StubPlacementInputs.over(slotStore),
            StubPlacementInputs.lenientTenantRegistry());
    service =
        new SlotService(
            engineTestSpecModules(),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            enablement,
            new SlotTimeoutProperties(),
            instanceService,
            instanceStore,
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            noRelay(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);

    SpecModuleRegistry specModules = mock(SpecModuleRegistry.class);
    SpecModule module = mock(SpecModule.class);
    when(specModules.byCategory(CATEGORY)).thenReturn(Optional.of(module));

    facade =
        new CategoryFacade(
            new CategoryService(specModules, instanceService, enablement, slotStore),
            instanceService,
            enablement,
            mock(AuditService.class),
            () -> facade);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "after a completed acquire (slot persisted), disable -> 409 (the fresh in-lock count sees the"
          + " active slot)")
  void disableAfterCompletedAcquire_returns409() {
    when(driver.requiresInstances()).thenReturn(true);
    registerHealthyInstance();

    acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID);
    assertThat(slotStore.findAll()).hasSize(1);

    assertThatThrownBy(() -> facade.disable(CATEGORY))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
    assertThat(enablement.isEnabled(CATEGORY)).isTrue();
    assertThat(slotStore.findAll()).hasSize(1);
  }

  @Test
  @DisplayName(
      "after disable returns 200, instance-backed acquire -> 400 CATEGORY_DISABLED via in-lock"
          + " enabled re-check, no slot persisted")
  void acquireAfterDisable_instanceBacked_returns400() {
    when(driver.requiresInstances()).thenReturn(true);
    registerHealthyInstance();

    facade.disable(CATEGORY);
    assertThat(enablement.isEnabled(CATEGORY)).isFalse();

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName(
      "after disable returns 200, acquire with no registered instance -> 400 CATEGORY_DISABLED"
          + " (pre-placement check), no slot persisted")
  void acquireAfterDisable_instanceless_returns400() {
    facade.disable(CATEGORY);
    assertThat(enablement.isEnabled(CATEGORY)).isFalse();

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName(
      "disable commits while acquire waits for the instance row lock -> in-lock enabled re-check"
          + " -> 400 CATEGORY_DISABLED, no slot (C1 TOCTOU guard)")
  void acquireDisabledWhileWaitingForRowLock_returns400() {
    when(driver.requiresInstances()).thenReturn(true);
    InstanceEntity row = healthyInstanceRow();

    AtomicBoolean controlEnabled = new AtomicBoolean(true);
    SlotService control =
        slotServiceOver(
            storeWithInterleavedDisable(row, controlEnabled, new AtomicBoolean(false)),
            enablementOver(controlEnabled));
    acquire(control, new AcquireRequest(spec("idx-1")), OWNER_ID);
    assertThat(slotStore.findAll()).hasSize(1);

    AtomicBoolean enabled = new AtomicBoolean(true);
    InstanceRepository store = storeWithInterleavedDisable(row, enabled, new AtomicBoolean(true));
    CategoryEnablement enablementMock = enablementOver(enabled);
    SlotService flipped = slotServiceOver(store, enablementMock);

    assertThatThrownBy(() -> acquire(flipped, new AcquireRequest(spec("idx-2")), OWNER_ID))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));

    InOrder order = inOrder(store, enablementMock);
    order.verify(store).findByCategoryAndNameForUpdate(CATEGORY, row.getName());
    order.verify(enablementMock).isEnabled(CATEGORY);

    assertThat(slotStore.findAll()).hasSize(1);
  }

  @Test
  @DisplayName(
      "deregister commits while acquire waits for the instance row lock -> 503"
          + " NO_AVAILABLE_INSTANCE (row disappeared), no slot persisted")
  void acquireAfterDeregisterCommitted_returns503() {
    when(driver.requiresInstances()).thenReturn(true);
    InstanceEntity row = healthyInstanceRow();

    SlotService control = slotServiceOver(storeWithInterleavedDeregister(row, false), enablement);
    acquire(control, new AcquireRequest(spec("idx-1")), OWNER_ID);
    assertThat(slotStore.findAll()).hasSize(1);

    SlotService flipped = slotServiceOver(storeWithInterleavedDeregister(row, true), enablement);

    assertThatThrownBy(() -> acquire(flipped, new AcquireRequest(spec("idx-2")), OWNER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE);
              assertThat(e.getMessage()).contains("disappeared during placement");
            });

    assertThat(slotStore.findAll()).hasSize(1);
  }

  private void registerHealthyInstance() {
    instanceStore.save(healthyInstanceRow());
  }

  private static EngineTestSlotSpec spec(String resourceName) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec(resourceName, null);
    spec.setTimeoutSeconds(600);
    return spec;
  }

  private static InstanceEntity healthyInstanceRow() {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName("pg-a");
    entity.setEndpoint("jdbc:postgresql://pg-a:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    entity.setHealthy(true);
    return entity;
  }

  private InstanceRepository storeWithInterleavedDisable(
      InstanceEntity row, AtomicBoolean enabled, AtomicBoolean disableCommits) {
    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenReturn(List.of(row));
    when(store.findByCategoryAndName(CATEGORY, row.getName())).thenReturn(Optional.of(row));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, row.getName()))
        .thenAnswer(
            inv -> {
              if (disableCommits.get()) {
                enabled.set(false);
              }
              return Optional.of(row);
            });
    return store;
  }

  private InstanceRepository storeWithInterleavedDeregister(
      InstanceEntity row, boolean deregistered) {
    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenReturn(List.of(row));
    when(store.findByCategoryAndName(CATEGORY, row.getName())).thenReturn(Optional.of(row));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, row.getName()))
        .thenAnswer(inv -> deregistered ? Optional.empty() : Optional.of(row));
    return store;
  }

  private CategoryEnablement enablementOver(AtomicBoolean enabled) {
    CategoryEnablement enablementMock = mock(CategoryEnablement.class);
    when(enablementMock.isEnabled(CATEGORY)).thenAnswer(inv -> enabled.get());
    return enablementMock;
  }

  private SlotService slotServiceOver(InstanceRepository store, CategoryEnablement enablement) {
    return new SlotService(
        engineTestSpecModules(),
        slotStore,
        LoopbackRepositories.snapshotRepository(),
        SnapshotStoreProviders.empty(),
        enablement,
        new SlotTimeoutProperties(),
        new InstanceService(
            store,
            engineTestSpecModules(),
            slotStore,
            StubPlacementInputs.lenientPoolRepository(),
            ServiceTestStubs.credentialGroupRepository(),
            enablement,
            StubPlacementInputs.over(slotStore),
            StubPlacementInputs.lenientTenantRegistry()),
        store,
        ServiceTestStubs.credentialGroupRepository(),
        new MockEnvironment(),
        mock(AuditService.class),
        mock(AgentOperationService.class),
        mock(AgentRepository.class),
        noRelay(),
        mock(SnapshotQuotaGuard.class),
        StubPlacementInputs.affinityService(),
        mock(AuditQueryService.class),
        slot -> driver);
  }

  private static SpecModuleRegistry engineTestSpecModules() {
    return new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
  }

  private SlotEntity acquire(SlotService svc, AcquireRequest request, String owner) {
    SlotEntity slot =
        svc.assembleAndPersistAllocating(request, owner, null, PlacementIdentity.PLATFORM);
    try {
      AcquireResult out = svc.driverAcquire(slot, null);
      SeedSpec seed = request.spec().seed();
      return svc.finalizeAcquire(
          slot.getSlotId(),
          out,
          seed != null && !seed.isEmpty(),
          null,
          System.currentTimeMillis(),
          PlacementIdentity.PLATFORM);
    } catch (RuntimeException e) {
      svc.abortAcquire(slot, e, System.currentTimeMillis(), true);
      throw e;
    }
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }
}
