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
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlotServiceReservedNameTest {

  private static final String CATEGORY = "engine-test";
  private static final String OWNER_ID = "u1";

  private SlotRepository slotStore;
  private SlotDriver driver;
  private InstanceRepository instanceStore;
  private SlotService service;

  @BeforeEach
  void setUp() {
    AuthContext.set("7", "it-runner", UserRole.USER);
    slotStore = LoopbackRepositories.slotRepository();
    instanceStore = LoopbackRepositories.instanceRepository();
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(driver.requiresInstances()).thenReturn(true);
    CategoryEnablement enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());
    service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            enablement,
            new SlotTimeoutProperties(),
            new InstanceService(
                instanceStore,
                new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
                slotStore,
                StubPlacementInputs.lenientPoolRepository(),
                ServiceTestStubs.credentialGroupRepository(),
                enablement,
                StubPlacementInputs.over(slotStore),
                StubPlacementInputs.lenientTenantRegistry()),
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
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static org.springframework.beans.factory.ObjectProvider<RelayLifecycle> noRelay() {

    return new org.springframework.beans.factory.ObjectProvider<>() {
      @Override
      public RelayLifecycle getIfAvailable() {
        return null;
      }
    };
  }

  private void registerInstance(String name, String adminUsername, String adminPassword) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName(name);
    entity.setEndpoint("jdbc:postgresql://pg-a:15432/kailash");
    entity.setAdminCredentials(
        adminUsername == null ? null : new SlotCredentials(adminUsername, adminPassword, null));
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    instanceStore.save(entity);
  }

  private static EngineTestSlotSpec spec(SlotCredentials requested) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("res-1", null);
    spec.setTimeoutSeconds(600);
    spec.setRequestedCredentials(requested);
    return spec;
  }

  @Test
  void acquire_requestedUsernameEqualsInstanceAdmin_rejected400() {
    registerInstance("pg-a", null, null);

    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec(new SlotCredentials("postgres", "pw123456", null))),
                    OWNER_ID,
                    null,
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("requestedCredentials.username is reserved (infrastructure account namespace)");

    org.mockito.Mockito.verify(driver, org.mockito.Mockito.never())
        .acquire(
            org.mockito.ArgumentMatchers
                .any());

    org.assertj.core.api.Assertions.assertThat(slotStore.count()).isZero();
  }

  @Test
  void acquire_reservedPrefixAndCaseInsensitiveName_rejected400_andLookalikeAllowed() {
    registerInstance("pg-a", null, null);

    for (String reserved : List.of("ROOT", "Tangka", "ku_0000abcd", "kg-deadbeef")) {
      assertThatThrownBy(
              () ->
                  service.assembleAndPersistAllocating(
                      new AcquireRequest(spec(new SlotCredentials(reserved, "Str0ngPass!9", null))),
                      OWNER_ID,
                      null,
                      PlacementIdentity.PLATFORM))
          .isInstanceOf(BadRequestException.class)
          .hasMessage(
              "requestedCredentials.username is reserved (infrastructure account namespace)");
    }

    assertThatCode(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec(new SlotCredentials("kuang", "Str0ngPass!9", null))),
                    OWNER_ID,
                    null,
                    PlacementIdentity.PLATFORM))
        .doesNotThrowAnyException();
  }

  @Test
  void acquire_requestedUsernameDifferentFromAdmin_passesCheck1() {
    registerInstance("pg-a", "postgres", "kailash");
    when(driver.acquire(any()))
        .thenReturn(
            new com.wxcount.kailash.sdk.driver.AcquireResult(
                new SlotCredentials("ku_abcd1234", "pass", null), "res-1"));

    assertThatCode(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec(new SlotCredentials("someuser", "pw123456", null))),
                    OWNER_ID,
                    null,
                    PlacementIdentity.PLATFORM))
        .doesNotThrowAnyException();
  }

  @Test
  void acquire_reservedName_instanceless_stillRejected400BeforePlacement() {
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec(new SlotCredentials("postgres", "pw123456", null))),
                    OWNER_ID,
                    null,
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("requestedCredentials.username is reserved (infrastructure account namespace)");
    org.assertj.core.api.Assertions.assertThat(slotStore.count()).isZero();
  }

  @Test
  void acquire_nonReservedName_instanceless_placementUnavailable503() {
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    new AcquireRequest(spec(new SlotCredentials("someuser", "pw123456", null))),
                    OWNER_ID,
                    null,
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            com.wxcount.common.exception.ServiceUnavailableException.class,
            e ->
                org.assertj.core.api.Assertions.assertThat(e.getMessage())
                    .doesNotContain("reserved"));
  }
}
