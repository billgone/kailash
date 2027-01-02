/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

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
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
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
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlotServicePlacementTest {

  private static final String CATEGORY = "engine-test";
  private static final String INSTANCE_ENDPOINT = "jdbc:postgresql://pg-a:15432/kailash";

  private static final String OWNER_ID = "u1";

  private SlotRepository slotStore;
  private SlotDriver driver;
  private InstanceRepository instanceStore;
  private SlotService service;

  private ShellRequest capturedRequest;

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
    slotStore = LoopbackRepositories.slotRepository();
    instanceStore = LoopbackRepositories.instanceRepository();
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(driver.requiresInstances()).thenReturn(true);

    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> {
              capturedRequest = inv.getArgument(0, ShellRequest.class);
              return new AcquireResult(
                  null, capturedRequest.resourceName(), new EngineTestConnection());
            });
    service = newService(new MockEnvironment());
  }

  private SlotService newService(MockEnvironment env) {
    CategoryEnablement enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());
    return new SlotService(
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
        env,
        mock(AuditService.class),
        mock(AgentOperationService.class),
        mock(AgentRepository.class),
        noRelay(),
        mock(SnapshotQuotaGuard.class),
        StubPlacementInputs.affinityService(),
        mock(AuditQueryService.class),
        slot -> driver);
  }

  private void registerInstance(String name, int capacity) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName(name);
    entity.setEndpoint(INSTANCE_ENDPOINT);
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(capacity);
    instanceStore.save(entity);
  }

  private static EngineTestSlotSpec spec(String resourceName) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec(resourceName, null);
    spec.setTimeoutSeconds(600);
    return spec;
  }

  private SlotEntity seedOccupyingSlot(String instanceName, String resourceName) {
    SlotEntity existing = new SlotEntity();
    existing.setSlotId("seed-" + resourceName);
    existing.setCategory(CATEGORY);
    existing.setInstanceName(instanceName);
    existing.setResourceName(resourceName);
    existing.setStatus(SlotStatus.ALLOCATED);
    existing.setCreatedAt(Instant.now());
    existing.setExpiresAt(Instant.now().plusSeconds(3600));
    slotStore.save(existing);
    return existing;
  }

  @Test
  @DisplayName(
      "requiresInstances: slot bound to selected instance, connection = driver write-back,"
          + " driver receives instance")
  void acquireBindsSelectedInstance() {
    registerInstance("pg-a", 10);

    SlotEntity entity = acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID);

    assertThat(entity.getInstanceName()).isEqualTo("pg-a");

    assertThat(entity.getConnection()).isInstanceOf(EngineTestConnection.class);
    Slot out = service.toSlot(entity);
    assertThat(out.instance()).isNotNull();
    assertThat(out.instance().name()).isEqualTo("pg-a");
    assertThat(out.connection()).isInstanceOf(EngineTestConnection.class);

    assertThat(capturedRequest).isNotNull();
    assertThat(capturedRequest.instance()).isNotNull();
    assertThat(capturedRequest.instance().name()).isEqualTo("pg-a");
  }

  @Test
  @DisplayName("tenant acquire: slot row carries tenantId + site snapshot + provider=false")
  void tenantAcquirePersistsTenantColumns() {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName("pg-t");
    entity.setEndpoint(INSTANCE_ENDPOINT);
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    entity.setTenantId("tenant-a");
    entity.setSite("site-x");
    instanceStore.save(entity);

    SlotEntity slot =
        acquire(
            service,
            new AcquireRequest(spec("idx-t")),
            OWNER_ID,
            new PlacementIdentity("tenant-a", null));

    assertThat(slot.getTenantId()).isEqualTo("tenant-a");
    assertThat(slot.getSite()).isEqualTo("site-x");
    assertThat(slot.isProvider()).isFalse();
  }

  @Test
  @DisplayName("no eligible instance: 503 NO_AVAILABLE_INSTANCE, no slot residue")
  void acquireNoEligibleInstance503() {

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE));
    assertThat(slotStore.findAll()).as("placement failure must not persist any slot").isEmpty();
  }

  @Test
  @DisplayName("AcquireResult connection is final even when the slot is placed on an instance")
  void acquireResultConnectionIsFinalWhenPlaced() {
    EngineTestConnection connection = new EngineTestConnection();
    registerInstance("pg-a", 10);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> {
              capturedRequest = inv.getArgument(0, ShellRequest.class);
              return new AcquireResult(null, capturedRequest.resourceName(), connection);
            });

    SlotEntity entity = acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID);

    assertThat(entity.getInstanceName()).isEqualTo("pg-a");
    assertThat(entity.getConnection()).isSameAs(connection);
    Slot out = service.toSlot(entity);
    assertThat(out.connection()).isSameAs(connection);
    assertThat(out.instance().name()).isEqualTo("pg-a");
  }

  @Test
  @DisplayName(
      "toSlot assembles contract fields; instance assembled from pool by instanceName, null when"
          + " instance row manually deleted")
  void toSlotAssemblesContractFieldsAndInstanceNullOnMissingRow() {
    SlotEntity e = new SlotEntity();
    e.setSlotId("s1");
    e.setCategory(CATEGORY);
    e.setResourceName("tenant_x");
    EngineTestConnection connection = new EngineTestConnection();
    e.setConnection(connection);
    e.setCredentials(new SlotCredentials("test", "test", null));
    e.setStatus(SlotStatus.PROVISIONED);

    Slot plain = service.toSlot(e);
    assertThat(plain.slotId()).isEqualTo("s1");
    assertThat(plain.category()).isEqualTo(CATEGORY);
    assertThat(plain.resourceName()).isEqualTo("tenant_x");
    assertThat(plain.connection()).isSameAs(connection);
    assertThat(plain.urls()).isEmpty();
    assertThat(plain.credentials().username()).isEqualTo("test");
    assertThat(plain.credentials().password()).isEqualTo("test");
    assertThat(plain.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(plain.instance()).isNull();

    registerInstance("pg-a", 10);
    e.setInstanceName("pg-a");
    Slot bound = service.toSlot(e);
    assertThat(bound.instance()).isNotNull();
    assertThat(bound.instance().name()).isEqualTo("pg-a");
    assertThat(bound.instance().endpoint()).isEqualTo(INSTANCE_ENDPOINT);

    e.setInstanceName("ghost");
    Slot missing = service.toSlot(e);
    assertThat(missing.instance()).isNull();
  }

  @Test
  @DisplayName("toSlot with unregistered category throws ISE from assembler.specModuleOf")
  void toSlotUnregisteredCategoryThrowsIse() {
    SlotEntity e = new SlotEntity();
    e.setSlotId("s-x");
    e.setCategory("no-such-category");
    e.setResourceName("r");
    e.setConnection(new EngineTestConnection());
    e.setCredentials(new SlotCredentials("u", "p", null));
    e.setStatus(SlotStatus.ALLOCATED);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.toSlot(e))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("no SpecModule registered for category: no-such-category");
  }

  @Test
  @DisplayName("instance capacity full: 503 NO_CAPACITY, no slot residue (no FAILED)")
  void acquireFullCapacity503NoResidue() {
    registerInstance("pg-a", 1);
    seedOccupyingSlot("pg-a", "occupied-1");

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));

    assertThat(slotStore.findAll())
        .as("capacity-full acquire must leave no residue (only the pre-seeded occupier)")
        .hasSize(1);
    assertThat(slotStore.findAll().get(0).getStatus()).isNotEqualTo(SlotStatus.FAILED);
  }

  @Test
  @DisplayName(
      "exclusive capacity=1: first acquire succeeds, second -> 503 NO_CAPACITY, exactly one"
          + " slot row persisted")
  void acquireExclusiveCapacity1SecondAcquireRejected() {
    registerInstance("pg-a", 1);

    SlotEntity first = acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID);

    assertThat(first.getInstanceName()).isEqualTo("pg-a");
    assertThat(first.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slotStore.findAll()).as("first acquire persists exactly one row").hasSize(1);

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-2")), OWNER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));

    assertThat(slotStore.findAll())
        .as("rejected second acquire must not add residue beyond the first slot")
        .hasSize(1);
    assertThat(slotStore.findAll().get(0).getSlotId()).isEqualTo(first.getSlotId());
  }

  @Test
  @DisplayName("driver.acquire throws: exception propagates, no residue (rollback = zero writes)")
  void acquireDriverFailureRollsBackNoResidue() {
    registerInstance("pg-a", 10);
    doThrow(new IllegalStateException("infra-down")).when(driver).acquire(any(ShellRequest.class));

    assertThatThrownBy(() -> acquire(service, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("infra-down");
    assertThat(slotStore.findAll())
        .as("driver failure must not persist any slot (no FAILED residue)")
        .isEmpty();
  }

  @Test
  @DisplayName("max-total reached: 503 NO_CAPACITY before placement, message carries the limit")
  void acquireTotalCapacityLimit503NoResidue() {
    MockEnvironment totalEnv =
        new MockEnvironment().withProperty("kailash.slot." + CATEGORY + ".max-total", "1");
    SlotService totalLimited = newService(totalEnv);
    registerInstance("pg-a", 10);
    registerInstance("pg-b", 10);
    seedOccupyingSlot("pg-a", "occupied-1");

    assertThatThrownBy(() -> acquire(totalLimited, new AcquireRequest(spec("idx-1")), OWNER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage()).contains("max-total").contains("1");
            });
    assertThat(slotStore.findAll())
        .as("max-total rejection must not add any slot beyond the pre-seeded occupier")
        .hasSize(1);
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }

  private SlotEntity acquire(SlotService svc, AcquireRequest request, String owner) {
    return acquire(svc, request, owner, PlacementIdentity.PLATFORM);
  }

  private SlotEntity acquire(
      SlotService svc, AcquireRequest request, String owner, PlacementIdentity identity) {
    SlotEntity slot = svc.assembleAndPersistAllocating(request, owner, null, identity);
    try {
      AcquireResult out = svc.driverAcquire(slot, null);
      SeedSpec seed = request.spec().seed();
      return svc.finalizeAcquire(
          slot.getSlotId(),
          out,
          seed != null && !seed.isEmpty(),
          null,
          System.currentTimeMillis(),
          identity);
    } catch (RuntimeException e) {
      svc.abortAcquire(slot, e, System.currentTimeMillis(), true);
      throw e;
    }
  }
}
