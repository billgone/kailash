/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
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
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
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
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotServiceVersionTest {

  private static final String OWNER_ID = "u1";

  private InstanceService instances;
  private SlotRepository slotStore;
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

    AuthContext.set("7", "it-runner", UserRole.USER);
    instances = mock(InstanceService.class);
    when(instances.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn("engine-test", "it-instance"));
    when(instances.findInstance("engine-test", "it-instance"))
        .thenReturn(
            java.util.Optional.of(ServiceTestStubs.instanceRow("engine-test", "it-instance")));
    when(instances.supportedVersionsOf("engine-test")).thenReturn(java.util.Optional.of(List.of()));
    slotStore = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn("engine-test");
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    service =
        new SlotService(
            engineTestSpecModules(),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instances,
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
  }

  @Test
  @DisplayName("empty list + version null: passes, driver.acquire is called")
  void acquire_emptySupported_nullVersion_passes() {
    when(instances.supportedVersionsOf("engine-test")).thenReturn(java.util.Optional.of(List.of()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion(null);

    acquire(new AcquireRequest(spec), OWNER_ID);

    verify(driver).acquire(argThat(s -> s != null && "idx-1".equals(s.resourceName())));
  }

  @Test
  @DisplayName(
      "empty list + version non-null: 400 SPEC_FIELD_INVALID \"does not support version selection\", driver.acquire not called")
  void acquire_emptySupported_nonNullVersion_throwsBadRequest() {
    when(instances.supportedVersionsOf("engine-test")).thenReturn(java.util.Optional.of(List.of()));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion("8");

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            t ->
                assertThat(((BadRequestException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID))
        .hasMessageContaining("does not support version selection");

    verify(driver, never()).acquire( any( ShellRequest.class));

    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName("list exact match (8 against 8): passes, driver.acquire is called")
  void acquire_exactMatch_passes() {
    when(instances.supportedVersionsOf("engine-test"))
        .thenReturn(java.util.Optional.of(List.of("8")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion("8");

    acquire(new AcquireRequest(spec), OWNER_ID);

    verify(driver).acquire(argThat(s -> s != null && "idx-1".equals(s.resourceName())));
  }

  @Test
  @DisplayName("list N.* prefix match (9.* against 9.4.2): passes, driver.acquire is called")
  void acquire_wildcardMatch_passes() {
    when(instances.supportedVersionsOf("engine-test"))
        .thenReturn(java.util.Optional.of(List.of("9.*")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion("9.4.2");

    acquire(new AcquireRequest(spec), OWNER_ID);

    verify(driver).acquire(argThat(s -> s != null && "idx-1".equals(s.resourceName())));
  }

  @Test
  @DisplayName(
      "non-empty list + version null (plugin default version): passes, driver.acquire is called")
  void acquire_nonEmptySupported_nullVersion_passes() {
    when(instances.supportedVersionsOf("engine-test"))
        .thenReturn(java.util.Optional.of(List.of("8.*", "9.*")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion(null);

    acquire(new AcquireRequest(spec), OWNER_ID);

    verify(driver).acquire(argThat(s -> s != null && "idx-1".equals(s.resourceName())));
  }

  @Test
  @DisplayName(
      "list mismatch: 400 SPEC_FIELD_INVALID, message contains the supported list and the received value, driver.acquire not called")
  void acquire_versionMismatch_throwsBadRequest() {
    when(instances.supportedVersionsOf("engine-test"))
        .thenReturn(java.util.Optional.of(List.of("8.*", "9.*")));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    spec.setVersion("5.7");

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            t ->
                assertThat(((BadRequestException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID))
        .hasMessageContaining("[8.*, 9.*]")
        .hasMessageContaining("5.7");

    verify(driver, never()).acquire( any( ShellRequest.class));

    assertThat(slotStore.findAll()).isEmpty();
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }

  private static SpecModuleRegistry engineTestSpecModules() {
    return new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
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
}
