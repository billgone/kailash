/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.agent.dispatch.AgentSlotDriverResolver;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementEngine;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.PlacementInputs;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.repository.TenantRepository;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.plugin.minio.MinioSpecModule;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InstanceServiceTest {

  private static final String CATEGORY = "postgresql";

  private StubDriver driver;
  private SpecModuleRegistry specModules;
  private InstanceService service;
  private InstanceRepository instanceStore;
  private SlotRepository slotRepository;
  private PgPoolResourceRepository poolResourceRepository;
  private CredentialGroupRepository groupRepository;
  private CategoryEnablement enablement;

  private Logger serviceLogger;
  private ListAppender<ILoggingEvent> serviceLogEvents;
  private Level serviceLoggerOriginalLevel;

  private void bindGroup(
      String category, String instance, String tenant, String username, String password) {
    CredentialGroupEntity group =
        new CredentialGroupEntity(category, instance, tenant, username, password);
    org.mockito.Mockito.when(
            groupRepository.findInstanceNamesByCategoryAndTenantIdAndUsername(
                category, tenant, username))
        .thenReturn(java.util.Set.of(instance));
  }

  @BeforeEach
  void setUp() {
    instanceStore = LoopbackRepositories.instanceRepository();
    slotRepository = LoopbackRepositories.slotRepository();
    poolResourceRepository = LoopbackRepositories.pgPoolResourceRepository();
    groupRepository = org.mockito.Mockito.mock(CredentialGroupRepository.class);

    driver = new StubDriver(List.of("8.*", "9.*"), 16);

    enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin.postgresql.enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());

    specModules =
        new SpecModuleRegistry(
            List.of(new PgStubSpecModule(), new RedisStubSpecModule(), new MinioSpecModule()));
    enablement.setEnabled("redis", true);
    service =
        new InstanceService(
            instanceStore,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    serviceLogger = (Logger) LoggerFactory.getLogger(InstanceService.class);
    serviceLoggerOriginalLevel = serviceLogger.getLevel();
    serviceLogger.setLevel(Level.DEBUG);
    serviceLogEvents = new ListAppender<>();
    serviceLogEvents.start();
    serviceLogger.addAppender(serviceLogEvents);
  }

  @AfterEach
  void tearDown() {
    serviceLogger.detachAppender(serviceLogEvents);
    serviceLogger.setLevel(serviceLoggerOriginalLevel);
  }

  @Test
  @DisplayName("lockAllForCategory: returns all rows of the category in name-ascending order")
  void lockAllForCategoryReturnsRowsNameAscending() {
    register(service, CATEGORY, "pg-c", "8.4");
    register(service, CATEGORY, "pg-a", "8.4");
    register(service, CATEGORY, "pg-b", "8.4");

    assertThat(service.lockAllForCategory(CATEGORY))
        .extracting(InstanceEntity::getName)
        .containsExactly("pg-a", "pg-b", "pg-c");
  }

  @Test
  @DisplayName("lockInstance: registered -> Optional of the locked row; unregistered -> empty")
  void lockInstanceReturnsLockedRow() {
    register(service, CATEGORY, "pg-1", "8.4");

    assertThat(service.lockInstance(CATEGORY, "pg-1"))
        .isPresent()
        .get()
        .extracting(InstanceEntity::getName)
        .isEqualTo("pg-1");
    assertThat(service.lockInstance(CATEGORY, "ghost")).isEmpty();
  }

  @Test
  @DisplayName(
      "selectAndLock no eligible for requested version -> 503 message carries the requested"
          + " version")
  void selectAndLockEmptyMessageCarriesVersion() {
    register(service, CATEGORY, "pg-c", "9.1");

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE);
              assertThat(e.getMessage()).contains(" version 8.*");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock group pinned instance full -> 409 SLOT_PLACEMENT_CONFLICT message carries the"
          + " bound instance")
  void selectAndLockGroupFullMessageCarriesGroupSuffix() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    bindGroup(CATEGORY, "pg-a", null, "alice", "alicepw");

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT);
              assertThat(e.getMessage()).contains("pg-a").contains("cross-site migration");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: version-mismatched candidates are filtered pre-lock (never locked at all)")
  void selectAndLockVersionPrefilterSkipsMismatchedLock() {
    register(service, CATEGORY, "pg-a", "8.4");
    register(service, CATEGORY, "pg-c", "9.1");
    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(anyString(), anyString()))
        .thenAnswer(
            inv ->
                instanceStore.findByCategoryAndNameForUpdate(
                    inv.getArgument(0), inv.getArgument(1)));
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-a");

    verify(store, never()).findByCategoryAndNameForUpdate(CATEGORY, "pg-c");
  }

  @Test
  @DisplayName("validateAgentInstance: unknown category -> 404 CATEGORY_NOT_FOUND")
  void unknownCategory404() {
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    "ghost",
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://ghost:15432/db",
                    null,
                    10,
                    List.of("8.*", "9.*")))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));
  }

  @Test
  @DisplayName(
      "validateAgentInstance: null version when driver is versioned -> 400 INVALID_ARGUMENT")
  void versionRequiredWhenDriverVersioned() {
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    null,
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    10,
                    List.of("8.*", "9.*")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName(
      "validateAgentInstance: non-null version on versionless driver -> 400; null version passes")
  void versionlessDriverRejectsNonNullVersion() {

    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    10,
                    List.of()))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED));

    service.validateAgentInstance(
        CATEGORY, "pg-1", null, "jdbc:postgresql://agent:15432/db", null, 10, List.of());
  }

  @Test
  void supportedVersionsOf_emptyCategoryReturnsEmptyAndRegisteredRowsAggregate() {
    assertThat(service.supportedVersionsOf(CATEGORY)).isEmpty();

    register(service, CATEGORY, "pg-a", "8.4");
    register(service, CATEGORY, "pg-b", "9.1");

    assertThat(service.supportedVersionsOf(CATEGORY)).isEqualTo(Optional.of(List.of()));
  }

  @Test
  void groupBoundOf_keepsSameTenantAndDeletedInstancesAndPlatformScopeIsUnnarrowed() {
    InstanceEntity local = new InstanceEntity();
    local.setName("pg-local");
    local.setTenantId("tenant-a");
    Set<String> pinned = Set.of("pg-local", "pg-deleted");
    when(groupRepository.findInstanceNamesByCategoryAndTenantIdAndUsername(
            CATEGORY, "tenant-a", "group-user"))
        .thenReturn(pinned);
    when(groupRepository.findInstanceNamesByCategoryAndTenantIdAndUsername(
            CATEGORY, null, "group-user"))
        .thenReturn(pinned);

    Set<String> tenantBound =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            service,
            "groupBoundOf",
            CATEGORY,
            "group-user",
            new PlacementIdentity("tenant-a", null),
            List.of(local));
    Set<String> platformBound =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            service,
            "groupBoundOf",
            CATEGORY,
            "group-user",
            PlacementIdentity.PLATFORM,
            List.of(local));

    assertThat(tenantBound).containsExactlyInAnyOrder("pg-local", "pg-deleted");
    assertThat(platformBound).isEqualTo(pinned);
  }

  @Test
  @DisplayName("validateAgentInstance: capacity=null -> 400 INVALID_ARGUMENT")
  void registerRejectsMissingCapacity() {
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    null,
                    List.of("8.*", "9.*")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName("validateAgentInstance: minio endpoint with a path -> 400 INVALID_ARGUMENT")
  void minioEndpointRejectsPath() {
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    "minio",
                    "minio-1",
                    null,
                    "http://localhost:9000/minio-tenant",
                    null,
                    10,
                    List.of()))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName("validateAgentInstance: minio bare HTTP endpoint passes")
  void minioBareHttpEndpointPasses() {
    assertThatCode(
            () ->
                service.validateAgentInstance(
                    "minio", "minio-1", null, "http://localhost:9000", null, 10, List.of()))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("validateAgentInstance: postgresql JDBC endpoint with database path still passes")
  void postgresqlJdbcEndpointWithPathStillPasses() {
    assertThatCode(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://pg-host:15432/kailash",
                    null,
                    10,
                    List.of("8.*", "9.*")))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "selectAndLock: least-slots among healthy + version-matched; ties broken by name"
          + " (deterministic order)")
  void selectAndLockLeastUsedAmongHealthyAndVersionMatched() {
    register(service, CATEGORY, "pg-a", "8.4");
    register(service, CATEGORY, "pg-b", "8.4");
    register(service, CATEGORY, "pg-c", "9.1");
    instanceStore.findByCategoryAndName(CATEGORY, "pg-b").orElseThrow().setHealthy(false);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));

    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }

    assertThat(
            service
                .selectAndLock(CATEGORY, "9.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-c");

    register(service, CATEGORY, "pg-d", "8.4");
    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-d");
    }

    slotRepository.save(fakeSlot(CATEGORY, "pg-d"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-d"));
    for (int i = 0; i < 20; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }
  }

  @Test
  @DisplayName(
      "selectAndLock: skips full instance (cap=1, 1 slot) -> SLOT-1015 NO_CAPACITY, not 1010")
  void selectAndLockSkipsFullInstance() {
    register(service, CATEGORY, "pg-1", "8.4", 1);
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));
  }

  @Test
  @DisplayName(
      "selectAndLock: full candidate skipped in the re-check loop -> next candidate with free"
          + " capacity chosen")
  void selectAndLockSkipsFullCandidateAndPicksNext() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    register(service, CATEGORY, "pg-b", "8.4", 10);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    assertThat(
            service
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: capacity re-check inside the lock overrides stale pre-read -> switches"
          + " candidate (concurrent fill during lock wait)")
  void selectAndLockInLockRecheckSwitchesCandidateOnConcurrentFill() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    register(service, CATEGORY, "pg-b", "8.4", 10);
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    InstanceService overMockStore =
        new InstanceService(
            storeWithConcurrentFill(CATEGORY, "pg-a"),
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");

    assertThat(slotRepository.countByInstanceNameAndPoolResourceIdIsNull(CATEGORY, "pg-a"))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "selectAndLock: snapshot-pinned instance flips unhealthy during lock wait -> explicit"
          + " INSTANCE_UNREACHABLE (400), never falls through to NO_CAPACITY")
  void selectAndLockPinnedInstanceFlipsUnhealthyInsideLock() {
    register(service, CATEGORY, "pg-a", "8.4", 10);

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              instanceStore.markAgentDown(
                  CATEGORY,
                  "pg-a",
                  "agent-embedded",
                  java.time.Instant.now(),
                  "flipped during lock wait");
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(
                        "pg-a", AgentSlotDriverResolver.EMBEDDED_AGENT_ID),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            com.wxcount.common.exception.BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_UNREACHABLE));
  }

  @Test
  @DisplayName(
      "selectAndLock: non-pinned instance flips unhealthy during lock wait -> continue to next"
          + " candidate (normal failover)")
  void selectAndLockNonPinnedFlipsUnhealthyInsideLockContinues() {
    register(service, CATEGORY, "pg-a", "8.4", 10);
    register(service, CATEGORY, "pg-b", "8.4", 10);

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              instanceStore.markAgentDown(
                  CATEGORY,
                  "pg-a",
                  "agent-embedded",
                  java.time.Instant.now(),
                  "flipped during lock wait");
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });

    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"))
        .thenAnswer(inv -> instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"));
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: version re-check inside the lock overrides stale pre-read -> switches"
          + " candidate (version changed during lock wait)")
  void selectAndLockInLockRecheckSwitchesCandidateOnVersionChange() {
    register(service, CATEGORY, "pg-a", "8.4", 10);
    register(service, CATEGORY, "pg-b", "8.4", 10);

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              var locked = instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
              locked.ifPresent(e -> e.setVersion("9.1"));
              return locked;
            });

    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"))
        .thenAnswer(inv -> instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"));
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: snapshot-pinned instance fills up during lock wait -> NO_CAPACITY naming"
          + " the pinned instance")
  void selectAndLockPinnedInstanceFillsUpInsideLock() {
    register(service, CATEGORY, "pg-a", "8.4", 1);

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(
                        "pg-a", AgentSlotDriverResolver.EMBEDDED_AGENT_ID),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage()).contains("snapshot-pinned instance pg-a full");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: LOCAL snapshot (agentId=null) with only AGENT-owned candidates -> 409"
          + " SNAPSHOT_AGENT_UNAVAILABLE")
  void selectAndLockLocalSnapshotAllAgentCandidatesRejected() {
    agentRow(CATEGORY, "pg-agent-a", "agent-a");
    agentRow(CATEGORY, "pg-agent-b", "agent-b");

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(null, null),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE);
              assertThat(e.getMessage())
                  .contains("control-plane (LOCAL) instance")
                  .contains(CATEGORY);
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: AGENT snapshot with only LOCAL candidates -> 409 SNAPSHOT_AGENT_UNAVAILABLE"
          + " (mirror of the LOCAL-snapshot direction)")
  void selectAndLockAgentSnapshotAllLocalCandidatesRejected() {
    register(service, CATEGORY, "pg-local", "8.4");

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(null, "agent-a"),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE);
              assertThat(e.getMessage()).contains("agent agent-a").contains(CATEGORY);
            });
  }

  @Test
  @DisplayName("selectAndLock: picks least-used among candidates (cap=10, usage 2/1 -> the 1)")
  void selectAndLockPicksLeastUsedAmongCandidates() {
    register(service, CATEGORY, "pg-a", "8.4", 10);
    register(service, CATEGORY, "pg-b", "8.4", 10);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    String resourceOfB = slotRepository.save(fakeSlot(CATEGORY, "pg-b")).getResourceName();

    PlacedInstance placed =
        service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM);

    assertThat(placed.entity().getName()).isEqualTo("pg-b");

    assertThat(placed.existingResourceNames()).containsExactly(resourceOfB);
  }

  @Test
  @DisplayName(
      "selectAndLock: exclusive instance (cap=1) second acquire -> NO_CAPACITY (SLOT-1015),"
          + " not NO_AVAILABLE_INSTANCE")
  void selectAndLockExclusiveSecondAcquireRejected() {
    register(service, CATEGORY, "pg-1", "8.4", 1);
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {

              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getErrorCode().code()).isEqualTo("SLOT-1015");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: group affinity pins to the group's instance (beats least-slots);"
          + " pinned instance DOWN -> 409 GROUP_BOUND_UNAVAILABLE; unknown group -> normal"
          + " least-slots")
  void selectAndLockGroupAffinityPinsToGroupInstance() {

    register(service, CATEGORY, "pg-a", "8.4");
    register(service, CATEGORY, "pg-b", "8.4");
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    bindGroup(CATEGORY, "pg-a", null, "alice", "alicepw");

    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }

    instanceStore.findByCategoryAndName(CATEGORY, "pg-a").orElseThrow().setHealthy(false);
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT);
              assertThat(e.getMessage()).contains("pg-a").contains("cross-site migration");
            });

    instanceStore.findByCategoryAndName(CATEGORY, "pg-a").orElseThrow().setHealthy(true);
    assertThat(
            service
                .selectAndLock(CATEGORY, null, "bob", null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: same-group second acquire stays on the bound PROVIDER instance despite a"
          + " cheaper provider peer")
  void selectAndLockGroupBindingRetainsEmbeddedProviderInstance() {
    String tenantId = "tenant-a";
    TenantRepository tenantRepository = mock(TenantRepository.class);
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId(tenantId);
    tenant.setProviderFallback(true);
    when(tenantRepository.findByTenantId(tenantId)).thenReturn(Optional.of(tenant));

    when(tenantRepository.findByTenantIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));

    AgentRepository agentRepository = mock(AgentRepository.class);
    AgentEntity embeddedProvider = new AgentEntity();
    embeddedProvider.setAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID);
    embeddedProvider.setPool("PROVIDER");
    embeddedProvider.setWeight(1.0);
    when(agentRepository.findAll()).thenReturn(List.of(embeddedProvider));

    PlacementInputs placementInputs =
        new PlacementInputs(
            new TenantRegistryService(tenantRepository),
            agentRepository,
            mock(OperationRepository.class),
            slotRepository,
            poolResourceRepository,
            StubPlacementInputs.affinityService());
    InstanceService providerService =
        new InstanceService(
            instanceStore,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            placementInputs,
            new TenantRegistryService(tenantRepository));
    PlacementIdentity identity = new PlacementIdentity(tenantId, null);

    agentRow(CATEGORY, "pg-provider-bound", AgentSlotDriverResolver.EMBEDDED_AGENT_ID);
    PlacedInstance first = providerService.selectAndLock(CATEGORY, null, "alice", null, identity);
    assertThat(first.entity().getName()).isEqualTo("pg-provider-bound");
    assertThat(first.providerFallback()).isTrue();

    slotRepository.save(fakeSlot(CATEGORY, "pg-provider-bound"));
    bindGroup(CATEGORY, "pg-provider-bound", tenantId, "alice", "alicepw");
    agentRow(CATEGORY, "pg-provider-cheaper", AgentSlotDriverResolver.EMBEDDED_AGENT_ID);

    PlacedInstance second = providerService.selectAndLock(CATEGORY, null, "alice", null, identity);
    assertThat(second.entity().getName()).isEqualTo("pg-provider-bound");
    assertThat(second.providerFallback()).isTrue();
  }

  @Test
  @DisplayName(
      "selectAndLock: instance row locks (candidate loop) precede the tenant row lock (global lock"
          + " order invariant)")
  void selectAndLock_instanceRowLocksPrecedeTenantRowLock() {
    String tenantId = "tenant-a";
    TenantRepository tenantRepository = mock(TenantRepository.class);
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId(tenantId);
    tenant.setProviderFallback(true);
    tenant.setProviderSlotQuota(16);

    when(tenantRepository.findByTenantId(tenantId)).thenReturn(Optional.of(tenant));
    when(tenantRepository.findByTenantIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));

    AgentRepository agentRepository = mock(AgentRepository.class);
    AgentEntity embeddedProvider = new AgentEntity();
    embeddedProvider.setAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID);
    embeddedProvider.setPool("PROVIDER");
    embeddedProvider.setWeight(1.0);
    when(agentRepository.findAll()).thenReturn(List.of(embeddedProvider));

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(anyString(), anyString()))
        .thenAnswer(
            inv ->
                instanceStore.findByCategoryAndNameForUpdate(
                    inv.getArgument(0), inv.getArgument(1)));

    agentRow(CATEGORY, "pg-provider-1", AgentSlotDriverResolver.EMBEDDED_AGENT_ID);

    InstanceService providerService =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            new PlacementInputs(
                new TenantRegistryService(tenantRepository),
                agentRepository,
                mock(OperationRepository.class),
                slotRepository,
                poolResourceRepository,
                StubPlacementInputs.affinityService()),
            new TenantRegistryService(tenantRepository));

    PlacedInstance placed =
        providerService.selectAndLock(
            CATEGORY, null, null, null, new PlacementIdentity(tenantId, null));
    assertThat(placed.providerFallback())
        .as("the PROVIDER fallback leg was actually taken, so the in-lock recheck really ran")
        .isTrue();

    InOrder inOrder = inOrder(tenantRepository, instanceStore);
    inOrder.verify(instanceStore).findByCategoryAndNameForUpdate(eq(CATEGORY), anyString());
    inOrder.verify(tenantRepository).findByTenantIdForUpdate("tenant-a");
  }

  @Test
  @DisplayName(
      "reverifyProviderQuotaUnderLock: tenant row missing -> InternalErrorException (fail-fast)")
  void reverifyQuotaUnderLock_tenantRowMissing_failsFast() {
    TenantRepository tenantRepository = mock(TenantRepository.class);
    when(tenantRepository.findByTenantIdForUpdate("tenant-a")).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                reverifyServiceOver(tenantRepository)
                    .reverifyProviderQuotaUnderLock("tenant-a", CATEGORY, "8.*", null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("disappeared during provider-quota recheck");
  }

  @Test
  @DisplayName("reverifyProviderQuotaUnderLock: null quota (unlimited) -> passes")
  void reverifyQuotaUnderLock_nullQuota_passes() {
    TenantRepository tenantRepository = mock(TenantRepository.class);
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId("tenant-a");
    when(tenantRepository.findByTenantIdForUpdate("tenant-a")).thenReturn(Optional.of(tenant));

    assertThatCode(
            () ->
                reverifyServiceOver(tenantRepository)
                    .reverifyProviderQuotaUnderLock("tenant-a", CATEGORY, "8.*", null))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("reverifyProviderQuotaUnderLock: active provider slots below quota -> passes")
  void reverifyQuotaUnderLock_countBelowQuota_passes() {
    TenantRepository tenantRepository = mock(TenantRepository.class);
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId("tenant-a");
    tenant.setProviderSlotQuota(2);
    when(tenantRepository.findByTenantIdForUpdate("tenant-a")).thenReturn(Optional.of(tenant));
    SlotEntity active = fakeSlot(CATEGORY, "pg-provider-1");
    active.setTenantId("tenant-a");
    active.setProvider(true);
    slotRepository.save(active);

    assertThatCode(
            () ->
                reverifyServiceOver(tenantRepository)
                    .reverifyProviderQuotaUnderLock("tenant-a", CATEGORY, "8.*", null))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "reverifyProviderQuotaUnderLock: active provider slots reach quota -> 409 with the shared"
          + " PlacementEngine message")
  void reverifyQuotaUnderLock_countReachesQuota_conflictWithSharedMessage() {
    TenantRepository tenantRepository = mock(TenantRepository.class);
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId("tenant-a");
    tenant.setProviderSlotQuota(2);
    when(tenantRepository.findByTenantIdForUpdate("tenant-a")).thenReturn(Optional.of(tenant));
    for (int i = 0; i < 2; i++) {
      SlotEntity active = fakeSlot(CATEGORY, "pg-provider-1");
      active.setTenantId("tenant-a");
      active.setProvider(true);
      slotRepository.save(active);
    }

    assertThatThrownBy(
            () ->
                reverifyServiceOver(tenantRepository)
                    .reverifyProviderQuotaUnderLock("tenant-a", CATEGORY, "8.*", null))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT);
              assertThat(e.getMessage())
                  .isEqualTo(PlacementEngine.quotaExhaustedMessage("tenant-a", 2, 2));
            });
  }

  private InstanceService reverifyServiceOver(TenantRepository tenantRepository) {
    return new InstanceService(
        instanceStore,
        specModules,
        slotRepository,
        poolResourceRepository,
        groupRepository,
        enablement,
        StubPlacementInputs.over(slotRepository, poolResourceRepository),
        new TenantRegistryService(tenantRepository));
  }

  @Test
  @DisplayName("selectAndLock with no eligible instance -> 503 NO_AVAILABLE_INSTANCE")
  void selectAndLockEmptyThrows503() {
    register(service, CATEGORY, "pg-a", "8.4");
    instanceStore.findByCategoryAndName(CATEGORY, "pg-a").orElseThrow().setHealthy(false);
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE);
              assertThat(e.getMessage())
                  .contains(
                      " (see registered instances at GET /api/categories/"
                          + CATEGORY
                          + "/instances)");
            });
  }

  @Test
  @DisplayName("selectAndLock: no healthy candidate -> WARN with candidate snapshot before the 503")
  void selectAndLockNoHealthyLogsCandidateSnapshot() {
    register(service, CATEGORY, "pg-a", "8.4", 10);
    register(service, CATEGORY, "pg-b", "9.1", 4);
    InstanceEntity down = instanceStore.findByCategoryAndName(CATEGORY, "pg-a").orElseThrow();
    down.setHealthy(false);
    down.setLastProbeDetail("agent report: healthy=false, contexts=0");
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE));

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[slot-placement] acquire rejected")
                  .contains("category=" + CATEGORY)
                  .contains("reason=NO_HEALTHY")
                  .contains("requestedVersion=8.*")
                  .contains("pg-a(healthy=false, version=8.4, used=0/10")
                  .contains("lastProbeDetail=agent report: healthy=false, contexts=0)")
                  .contains("pg-b(healthy=true, version=9.1, used=1/4");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: all candidates at capacity (engine pre-filter) -> WARN with snapshot")
  void selectAndLockAllAtCapacityLogsCandidateSnapshot() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    register(service, CATEGORY, "pg-b", "8.4", 2);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[slot-placement] acquire rejected")
                  .contains("reason=ALL_AT_CAPACITY")
                  .contains("pg-a(healthy=true, version=8.4, used=1/1")
                  .contains("pg-b(healthy=true, version=8.4, used=2/2");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: every candidate fills up during lock wait -> WARN with in-lock reasons")
  void selectAndLockNoCapacityLogsInLockRejections() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    register(service, CATEGORY, "pg-b", "8.4", 1);

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));

    for (String name : List.of("pg-a", "pg-b")) {
      when(store.findByCategoryAndNameForUpdate(CATEGORY, name))
          .thenAnswer(
              inv -> {
                slotRepository.save(fakeSlot(CATEGORY, name));
                return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, name);
              });
    }
    InstanceService overMockStore =
        new InstanceService(
            store,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[slot-placement] acquire rejected")
                  .contains("reason=NO_CAPACITY")
                  .contains("pg-a (at capacity 1/1)")
                  .contains("pg-b (at capacity 1/1)");
            });
  }

  @Test
  @DisplayName("selectAndLock re-checks enabled inside the placement loop -> 400 CATEGORY_DISABLED")
  void selectAndLockDisabledCategory400() {
    register(service, CATEGORY, "pg-1", "8.4");
    enablement.setEnabled(CATEGORY, false);

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
  }

  @Test
  @DisplayName("list: unknown category -> 404; items carry live healthy + activeSlots + capacity")
  void listAssemblesLiveState() {
    assertThatThrownBy(() -> service.list("ghost"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));

    register(service, CATEGORY, "pg-a", "8.4", 5);
    register(service, CATEGORY, "pg-b", "8.4", 7);
    instanceStore.findByCategoryAndName(CATEGORY, "pg-b").orElseThrow().setHealthy(false);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));

    List<InstanceDescriptor> descriptors = service.list(CATEGORY);
    assertThat(descriptors).hasSize(2);
    InstanceDescriptor pgA =
        descriptors.stream().filter(d -> d.name().equals("pg-a")).findFirst().orElseThrow();
    InstanceDescriptor pgB =
        descriptors.stream().filter(d -> d.name().equals("pg-b")).findFirst().orElseThrow();
    assertThat(pgA.healthy()).isTrue();
    assertThat(pgA.activeSlots()).isEqualTo(1);
    assertThat(pgA.capacity()).isEqualTo(5);
    assertThat(pgB.healthy()).isFalse();
    assertThat(pgB.activeSlots()).isZero();
    assertThat(pgB.capacity()).isEqualTo(7);
  }

  @Test
  @DisplayName(
      "orphan context reconciliation: reported context outside slot ledger -> WARN with ids"
          + " and instance")
  void heartbeatOrphanContextsOutsideLedgerWarn() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-LEDGERED");

    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-A", "CTX-LEDGERED", "CTX-B"));

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-A")
                  .contains("CTX-B")
                  .doesNotContain("CTX-LEDGERED");
            });
  }

  @Test
  @DisplayName("all reported contexts ledgered: no orphan warning")
  void heartbeatLedgeredContextsNoWarning() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-A", "CTX-B");

    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-A", "CTX-B"));

    assertThat(serviceLogEvents.list)
        .noneSatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("outside the slot ledger"));
  }

  @Test
  @DisplayName(
      "reconciliation skipped while an in-flight ALLOCATING slot row exists: no orphan WARN,"
          + " debug skip log instead")
  void heartbeatSkipsReconciliationWhileAcquireInFlight() {
    directRow(CATEGORY, "pg-1");
    SlotEntity inFlight = fakeSlot(CATEGORY, "pg-1");
    inFlight.setStatus(SlotStatus.ALLOCATING);
    inFlight.setResourceName(null);
    slotRepository.save(inFlight);

    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-INFLIGHT"));

    assertThat(serviceLogEvents.list)
        .noneSatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("outside the slot ledger"))
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("in-flight acquire/provision");
            });
  }

  @Test
  @DisplayName(
      "reconciliation still reports orphans when no transitional row exists (gate does not"
          + " swallow real orphans)")
  void heartbeatStillWarnsOrphansWithoutTransitionalRow() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-LEDGERED");

    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-ORPHAN", "CTX-LEDGERED"));

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-ORPHAN")
                  .doesNotContain("CTX-LEDGERED");
            });
  }

  @Test
  @DisplayName(
      "persistAgentInstance new row: all live columns + AGENT origin/agentId + tenant/site +"
          + " optimistic health persisted")
  void persistAgentInstance_newRow_persistsAllColumns() {
    InstanceService.RegisteredInstanceHealth prior =
        service.persistAgentInstance(
            CATEGORY,
            "pg-agent-1",
            "8.4",
            "jdbc:postgresql://agent:15432/db",
            "http://agent:18888",
            5,
            List.of("8.*", "9.*"),
            "agent-1",
            "tenant-a",
            "site-main");

    assertThat(prior.wasHealthy()).as("新实例无健康翻转，wasHealthy 恒 true").isTrue();
    assertThat(prior.previousAgentId()).as("新实例原归属为 null").isNull();
    assertThat(prior.connectionAddressChanged()).as("新实例没有旧地址需要回收").isFalse();
    verify(instanceStore).findByCategoryAndNameForUpdate(CATEGORY, "pg-agent-1");
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-agent-1").orElseThrow();
    assertThat(row.getCategory()).isEqualTo(CATEGORY);
    assertThat(row.getName()).isEqualTo("pg-agent-1");
    assertThat(row.getAgentId()).as("agent ownership lands in the column").isEqualTo("agent-1");
    assertThat(row.getTenantId())
        .as("the instance tenant inherits the registered agent account")
        .isEqualTo("tenant-a");
    assertThat(row.getSite())
        .as("the instance site inherits the registered agent's declaration")
        .isEqualTo("site-main");
    assertThat(row.getVersion()).isEqualTo("8.4");
    assertThat(row.getEndpoint()).isEqualTo("jdbc:postgresql://agent:15432/db");
    assertThat(row.getManagementUrl()).isEqualTo("http://agent:18888");
    assertThat(row.getCapacity()).isEqualTo(5);
    assertThat(row.getSupportedVersions())
        .as("agent-reported category metadata lands on the entity (persisted as JSON since V016)")
        .containsExactly("8.*", "9.*");
    assertThat(row.isHealthy())
        .as("registered means a placement candidate (optimistic true)")
        .isTrue();
    assertThat(row.getProbeFailures()).isZero();
    assertThat(row.getRegisteredAt()).as("registration stamps the value").isNotNull();
  }

  @Test
  void persistAgentInstance_poolColumnsAreOverwrittenAndClearedOnReRegister() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-pool-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        3,
        "[{\"schemaSuffix\":\"app\",\"count\":3}]",
        "jdbc:postgresql://pgbouncer:6432/db",
        8,
        4);
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-pool-1").orElseThrow();
    assertThat(row.getCapabilities()).containsExactly("EMPTY_POOL");
    assertThat(row.getPoolCapacity()).isEqualTo(3);
    assertThat(row.getPoolWarmup()).contains("schemaSuffix", "app");
    assertThat(row.getPoolEndpoint()).isEqualTo("jdbc:postgresql://pgbouncer:6432/db");
    assertThat(row.getPgPoolSize()).isEqualTo(8);
    assertThat(row.getPgWorkerPoolSize()).isEqualTo(4);

    service.persistAgentInstance(
        CATEGORY,
        "pg-pool-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        null,
        null,
        null,
        null,
        null);
    InstanceEntity cleared =
        instanceStore.findByCategoryAndName(CATEGORY, "pg-pool-1").orElseThrow();
    assertThat(cleared.getCapabilities()).isNull();
    assertThat(cleared.getPoolCapacity()).isNull();
    assertThat(cleared.getPoolWarmup()).isNull();
    assertThat(cleared.getPoolEndpoint()).isNull();
    assertThat(cleared.getPgPoolSize()).isNull();
    assertThat(cleared.getPgWorkerPoolSize()).isNull();
  }

  @Test
  void validateAgentInstance_acceptsMissingPgWorkerPoolSizeForOlderAgents() {
    assertThatCode(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    null,
                    null,
                    null,
                    8,
                    null,
                    false))
        .doesNotThrowAnyException();
    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        null,
        null,
        null,
        null,
        8,
        null);
    assertThat(
            instanceStore
                .findByCategoryAndName(CATEGORY, "pg-1")
                .orElseThrow()
                .getPgWorkerPoolSize())
        .isNull();
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    null,
                    null,
                    null,
                    8,
                    0,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pgWorkerPoolSize must be positive");
  }

  @Test
  void validateAgentInstance_emptyPoolRequiresDeclarationEndpointAndPositivePgPoolSize() {
    var pool =
        new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
            .PoolDeclaration(3, List.of(group("app", false, 3)));
    assertThatCode(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    pool,
                    "jdbc:postgresql://pooler:6432/db",
                    1,
                    4,
                    true))
        .doesNotThrowAnyException();
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    null,
                    null,
                    0,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pgPoolSize must be positive");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    null,
                    null,
                    null,
                    true))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("has no pool declaration");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    pool,
                    " ",
                    null,
                    true))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("has no poolEndpoint");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    pool,
                    null,
                    8,
                    true))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("has no poolEndpoint");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    pool,
                    "http://169.254.169.254/latest",
                    8,
                    true))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    null,
                    pool,
                    null,
                    -1,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pgPoolSize must be positive");
    var invalidPool =
        new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
            .PoolDeclaration(0, List.of(group("app", false, 1)));
    for (boolean emptyPoolEnabled : new boolean[] {true, false}) {
      assertThatThrownBy(
              () ->
                  service.validateAgentInstance(
                      CATEGORY,
                      "pg-1",
                      "8.4",
                      "jdbc:postgresql://agent:15432/db",
                      null,
                      5,
                      List.of("8.*"),
                      List.of("EMPTY_POOL"),
                      invalidPool,
                      "jdbc:postgresql://pooler:6432/db",
                      1,
                      emptyPoolEnabled))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("pool.capacity must be positive");
    }
  }

  @Test
  void validatePoolDeclaration_checksEveryCapacityAndWarmupInvariant() {
    assertThatCode(
            () ->
                InstanceService.validatePoolDeclaration(
                    new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest
                        .AgentInstanceSpec.PoolDeclaration(
                        3, List.of(group("app", true, 1), group("app", false, 2))),
                    3))
        .doesNotThrowAnyException();
    assertThatCode(
            () ->
                InstanceService.validatePoolDeclaration(
                    new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest
                        .AgentInstanceSpec.PoolDeclaration(
                        1, List.of(group("a".repeat(51), false, 1))),
                    1))
        .doesNotThrowAnyException();
    assertInvalidPool(null, null, "pool.capacity must be positive");
    assertInvalidPool(0, List.of(group("app", false, 1)), "pool.capacity must be positive");
    assertInvalidPool(4, List.of(group("app", false, 1)), "driver.maxCapacity");
    assertInvalidPool(1, null, "pool.warmup must not be empty");
    assertInvalidPool(1, List.of(), "pool.warmup must not be empty");
    assertInvalidPool(
        1,
        java.util.Arrays.asList(
            (com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
                    .WarmupGroup)
                null),
        "count must be positive");
    assertInvalidPool(1, List.of(group("app", false, null)), "count must be positive");
    assertInvalidPool(1, List.of(group("app", false, 0)), "count must be positive");
    assertInvalidPool(1, List.of(group("bad-name", false, 1)), "schemaSuffix must match");
    assertInvalidPool(1, List.of(group("a".repeat(52), false, 1)), "schemaSuffix must match");
    assertInvalidPool(
        2, List.of(group("app", false, 1), group("app", null, 1)), "duplicate pool.warmup group");
    assertInvalidPool(1, List.of(group("app", false, 2)), "count sum must be <=");
  }

  private static void assertInvalidPool(
      Integer capacity,
      List<
              com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
                  .WarmupGroup>
          warmup,
      String message) {
    assertThatThrownBy(
            () ->
                InstanceService.validatePoolDeclaration(
                    new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest
                        .AgentInstanceSpec.PoolDeclaration(capacity, warmup),
                    3))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(message);
  }

  private static com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest
          .AgentInstanceSpec.WarmupGroup
      group(String suffix, Boolean privilege, Integer count) {
    return new com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest
        .AgentInstanceSpec.WarmupGroup(suffix, privilege, count);
  }

  @Test
  void persistAgentInstance_reportsEndpointAndPoolEndpointChangesWithPreviousValues() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        2,
        "[]",
        "jdbc:postgresql://pooler:6432/db",
        8);
    var unchanged =
        service.persistAgentInstance(
            CATEGORY,
            "pg-1",
            "8.4",
            "jdbc:postgresql://agent:15432/db",
            null,
            5,
            List.of("8.*"),
            "agent-1",
            null,
            null,
            List.of("EMPTY_POOL"),
            2,
            "[]",
            "jdbc:postgresql://pooler:6432/db",
            8);
    assertThat(unchanged.connectionAddressChanged()).isFalse();
    var endpointChanged =
        service.persistAgentInstance(
            CATEGORY,
            "pg-1",
            "8.4",
            "jdbc:postgresql://agent:15433/db",
            null,
            5,
            List.of("8.*"),
            "agent-1",
            null,
            null,
            List.of("EMPTY_POOL"),
            2,
            "[]",
            "jdbc:postgresql://pooler:6432/db",
            8);
    assertThat(endpointChanged.connectionAddressChanged()).isTrue();
    assertThat(endpointChanged.previousEndpoint()).isEqualTo("jdbc:postgresql://agent:15432/db");
    assertThat(endpointChanged.previousPoolEndpoint())
        .isEqualTo("jdbc:postgresql://pooler:6432/db");
    var poolChanged =
        service.persistAgentInstance(
            CATEGORY,
            "pg-1",
            "8.4",
            "jdbc:postgresql://agent:15433/db",
            null,
            5,
            List.of("8.*"),
            "agent-1",
            null,
            null,
            List.of("EMPTY_POOL"),
            2,
            "[]",
            "jdbc:postgresql://other-pooler:6432/db",
            8);
    assertThat(poolChanged.connectionAddressChanged()).isTrue();
    assertThat(poolChanged.previousPoolEndpoint()).isEqualTo("jdbc:postgresql://pooler:6432/db");
  }

  @Test
  void poolPlacement_readyResourcesDoNotConsumeCapacityButPreparingDo() {
    register(service, CATEGORY, "pg-1", "8.4", 1);
    poolResourceRepository.save(resource("ready", "pg-1", PgPoolResourceState.READY));
    assertThat(service.hasCapacityForOneLocked(CATEGORY, "pg-1")).isTrue();
    poolResourceRepository.save(resource("preparing", "pg-1", PgPoolResourceState.PREPARING));
    assertThat(service.hasCapacityForOneLocked(CATEGORY, "pg-1")).isFalse();
    assertThat(service.isCategoryEnabled(CATEGORY)).isTrue();
    enablement.setEnabled(CATEGORY, false);
    assertThat(service.isCategoryEnabled(CATEGORY)).isFalse();
    assertThatThrownBy(() -> service.hasCapacityForOneLocked(CATEGORY, "missing"))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("disappeared during pool placement");
  }

  @Test
  void rankPoolCandidates_returnsRankedTargetsAndMapsNoCapacity() {
    register(service, CATEGORY, "pg-a", "8.4", 1);
    register(service, CATEGORY, "pg-b", "8.4", 2);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    assertThat(
            service
                .rankPoolCandidates(
                    CATEGORY,
                    "8.*",
                    PlacementIdentity.PLATFORM,
                    instanceStore.findByCategory(CATEGORY))
                .rankedTargets())
        .extracting(InstanceEntity::getName)
        .containsExactly("pg-b");
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));
    assertThatThrownBy(
            () ->
                service.rankPoolCandidates(
                    CATEGORY,
                    "8.*",
                    PlacementIdentity.PLATFORM,
                    instanceStore.findByCategory(CATEGORY)))
        .isInstanceOf(ServiceUnavailableException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.NO_CAPACITY);
  }

  @Test
  void persistAgentInstance_preservesCompletionOnlyWhenPoolDeclarationAndAddressesAreUnchanged() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        2,
        "[{\"schemaSuffix\":\"app\",\"count\":2}]",
        "jdbc:postgresql://pooler:6432/db",
        8);
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    row.setPoolPrewarmCompleted(true);

    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        2,
        "[{\"schemaSuffix\":\"app\",\"count\":2}]",
        "jdbc:postgresql://pooler:6432/db",
        8);
    assertThat(row.isPoolPrewarmCompleted()).isTrue();

    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15433/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        2,
        "[{\"schemaSuffix\":\"app\",\"count\":2}]",
        "jdbc:postgresql://pooler:6432/db",
        8);
    assertThat(row.isPoolPrewarmCompleted()).isFalse();

    row.setPoolPrewarmCompleted(true);
    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15433/db",
        null,
        5,
        List.of("8.*"),
        "agent-1",
        null,
        null,
        List.of("EMPTY_POOL"),
        3,
        "[{\"schemaSuffix\":\"app\",\"count\":2}]",
        "jdbc:postgresql://pooler:6432/db",
        8);
    assertThat(row.isPoolPrewarmCompleted()).isFalse();
  }

  @Test
  void updateAgentInstanceGauges_returnsRepositoryAffectedRows() {
    InstanceRepository repository = mock(InstanceRepository.class);
    when(repository.updateAgentGauges(CATEGORY, "pg-1", "agent-1", Map.of("connections", 2L)))
        .thenReturn(1);
    InstanceService target =
        new InstanceService(
            repository,
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());
    assertThat(
            target.updateAgentInstanceGauges(
                CATEGORY, "pg-1", "agent-1", Map.of("connections", 2L)))
        .isEqualTo(1);
  }

  @Test
  void findInstanceAndFindInstanceForUpdate_returnRegisteredRowsAndEmptyForMissing() {
    register(service, CATEGORY, "pg-1", "8.4");
    assertThat(service.findInstance(CATEGORY, "pg-1"))
        .get()
        .extracting(InstanceEntity::getName)
        .isEqualTo("pg-1");
    assertThat(service.findInstanceForUpdate(CATEGORY, "pg-1"))
        .get()
        .extracting(InstanceEntity::getName)
        .isEqualTo("pg-1");
    assertThat(service.findInstance(CATEGORY, "missing")).isEmpty();
    assertThat(service.findInstanceForUpdate(CATEGORY, "missing")).isEmpty();
  }

  @Test
  void retireUnreportedInstance_missingOrReownedRowsAreNotDeleted() {
    assertThat(service.retireUnreportedInstance(CATEGORY, "missing", "agent-1")).isFalse();
    agentRow(CATEGORY, "pg-1", "agent-2");
    assertThat(service.retireUnreportedInstance(CATEGORY, "pg-1", "agent-1")).isFalse();
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-1")).isPresent();
  }

  private static PgPoolResourceEntity resource(
      String id, String instance, PgPoolResourceState state) {
    PgPoolResourceEntity resource = new PgPoolResourceEntity();
    resource.setId(id);
    resource.setInstanceName(instance);
    resource.setState(state);
    return resource;
  }

  @Test
  void validateAgentInstance_rejectsUnknownOrDuplicateCapabilitiesAndInvalidPoolSize() {
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("UNKNOWN"),
                    null,
                    null,
                    null,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown driver capability");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL", "EMPTY_POOL"),
                    null,
                    null,
                    null,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("duplicate driver capability");
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    5,
                    List.of("8.*"),
                    List.of("EMPTY_POOL"),
                    null,
                    null,
                    0,
                    false))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pgPoolSize must be positive");
  }

  @Test
  @DisplayName(
      "persistAgentInstance same-agent over an existing row: adminCredentials/attributes cleared,"
          + " tenant/site refreshed, registeredAt refreshed；previousAgentId = 同 agent（H1 合成策略下"
          + " 活行跨 agent 接管一律 409，见 crossAgentClash 用例）")
  void persistAgentInstance_overExistingRow_clearsSecretsRefreshesRegisteredAt() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        null,
        "agent-1",
        "tenant-default",
        null);

    Instant staleRegisteredAt = Instant.parse("2020-01-01T00:00:00Z");
    instanceStore
        .findByCategoryAndName(CATEGORY, "pg-1")
        .orElseThrow()
        .setRegisteredAt(staleRegisteredAt);

    InstanceEntity before = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    before.setAdminCredentials(
        new com.wxcount.kailash.sdk.dto.SlotCredentials("legacy-admin", "legacy-secret", null));
    before.setAttributes(java.util.Map.of("legacy", "value"));

    InstanceService.RegisteredInstanceHealth prior =
        service.persistAgentInstance(
            CATEGORY,
            "pg-1",
            "8.4",
            "jdbc:postgresql://agent:15432/db",
            null,
            5,
            null,
            "agent-1",
            "tenant-a",
            "site-main");

    assertThat(prior.wasHealthy()).as("既有行原本 healthy，覆盖不产生健康翻转").isTrue();

    assertThat(prior.previousAgentId()).as("返回锁内读出的原归属 agentId").isEqualTo("agent-1");
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    assertThat(row.getTenantId())
        .as(
            "same-agent re-register -> tenant rewritten to the account mapping's current tenant"
                + " (repeat register overwrites with the ownership status quo)")
        .isEqualTo("tenant-a");
    assertThat(row.getSite())
        .as("the site is likewise rewritten to the registering agent's declaration")
        .isEqualTo("site-main");
    assertThat(row.getAdminCredentials())
        .as("in agent form admin credentials are always NULL (a re-register clears them too)")
        .isNull();
    assertThat(row.getAttributes()).as("in agent form attributes are always NULL").isNull();
    assertThat(row.getRegisteredAt())
        .as("every register refreshes registeredAt (agent-only design section 4)")
        .isAfter(staleRegisteredAt);
  }

  @Test
  @DisplayName(
      "persistAgentInstance over DOWN AGENT row: healthy optimistically reset true, probeFailures"
          + " zeroed")
  void persistAgentInstance_overDownAgentRow_resetsHealthAndFailures() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        null,
        "agent-1",
        null,
        null);
    instanceStore.updateAgentHealthGuarded(
        CATEGORY, "pg-agent-1", "agent-1", Instant.now(), "heartbeat stale", 3, true, 0);
    instanceStore
        .findByCategoryAndName(CATEGORY, "pg-agent-1")
        .orElseThrow()
        .setDownSince(Instant.parse("2026-12-01T00:00:00Z"));

    InstanceService.RegisteredInstanceHealth prior =
        service.persistAgentInstance(
            CATEGORY,
            "pg-agent-1",
            "9.1",
            "jdbc:postgresql://agent:15433/db",
            null,
            5,
            null,
            "agent-2",
            null,
            null);

    assertThat(prior.wasHealthy())
        .as("行锁内读出原状态 unhealthy——调用方据此记 INSTANCE_HEALTH_CHANGE")
        .isFalse();
    assertThat(prior.previousAgentId())
        .as("跨 agent 接管时返回旧归属 agent-1，供 detail_json 留痕")
        .isEqualTo("agent-1");
    assertThat(prior.wasDownMarked()).isTrue();
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-agent-1").orElseThrow();
    assertThat(row.getDownSince()).as("register 结束 DOWN 幕次").isNull();
    assertThat(row.getAgentId()).as("归属切换为新注册方").isEqualTo("agent-2");
    assertThat(row.isHealthy())
        .as("re-registration means a placement candidate (optimistic reset)")
        .isTrue();
    assertThat(row.getProbeFailures())
        .as("re-registration zeroes the consecutive failure count")
        .isZero();
  }

  @Test
  @DisplayName(
      "persistAgentInstance cross-agent name clash -> 409 INSTANCE_AGENT_MISMATCH, row ownership"
          + " unchanged")
  void persistAgentInstance_crossAgentClash_conflict409() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-own",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        null,
        "public-agent",
        null,
        null);

    assertThatThrownBy(
            () ->
                service.persistAgentInstance(
                    CATEGORY,
                    "pg-own",
                    "8.4",
                    "jdbc:postgresql://evil:15432/db",
                    null,
                    5,
                    null,
                    "evil",
                    null,
                    null))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_AGENT_MISMATCH);
              assertThat(e.getErrorCode().httpStatus()).isEqualTo(409);
              assertThat(e.getMessage())
                  .contains("owned by agent public-agent")
                  .contains("registration by agent evil rejected");
            });
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-own").orElseThrow().getAgentId())
        .as("the rejected registration must not take ownership of the row")
        .isEqualTo("public-agent");
  }

  @Test
  @DisplayName("persistAgentInstance same-agent re-register -> normal upsert, no conflict")
  void persistAgentInstance_sameAgentReRegister_upsertsWithoutConflict() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-own",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        null,
        "agent-1",
        "tenant-a",
        null);
    instanceStore
        .findByCategoryAndName(CATEGORY, "pg-own")
        .orElseThrow()
        .setHealthy(false);

    service.persistAgentInstance(
        CATEGORY,
        "pg-own",
        "9.1",
        "jdbc:postgresql://agent:15433/db",
        null,
        7,
        null,
        "agent-1",
        "tenant-b",
        "site-x");

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-own").orElseThrow();
    assertThat(row.getAgentId()).isEqualTo("agent-1");
    assertThat(row.getVersion()).as("same-agent upsert overwrites live values").isEqualTo("9.1");
    assertThat(row.getEndpoint()).isEqualTo("jdbc:postgresql://agent:15433/db");
    assertThat(row.getCapacity()).isEqualTo(7);
    assertThat(row.getTenantId()).isEqualTo("tenant-b");
    assertThat(row.getSite()).isEqualTo("site-x");
    assertThat(row.isHealthy()).as("re-register optimistically resets healthy").isTrue();
  }

  @Test
  @DisplayName("listAgentInstances: repository rows passed through")
  void listAgentInstances_passesThroughRepositoryRows() {
    InstanceEntity row = new InstanceEntity();
    row.setCategory(CATEGORY);
    row.setName("pg-agent-1");
    row.setAgentId("agent-1");
    when(instanceStore.findByAgentIdOrderByNameAscCategoryAsc("agent-1")).thenReturn(List.of(row));

    assertThat(service.listAgentInstances("agent-1")).containsExactly(row);
  }

  @Test
  void leasedCount_excludesReadyResourcesAndDoesNotDoubleCountPooledSlots() {
    register(service, CATEGORY, "pg-pooled", "8.4", 2);
    SlotEntity pooled = fakeSlot(CATEGORY, "pg-pooled");
    pooled.setPoolResourceId("pool-in-use");
    pooled.setPoolResourceGeneration(3L);
    slotRepository.save(pooled);
    savePoolResource("pool-in-use", PgPoolResourceState.IN_USE);
    savePoolResource("pool-ready", PgPoolResourceState.READY);

    assertThat(service.list(CATEGORY).get(0).activeSlots()).isEqualTo(1);
    assertThat(
            service
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-pooled");

    savePoolResource("pool-recycling", PgPoolResourceState.RECYCLING);
    assertThat(service.list(CATEGORY).get(0).activeSlots()).isEqualTo(2);
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void sameInstanceName_postgresPoolDoesNotAffectRedisCapacityOrRetire() {
    register(service, CATEGORY, "shared", "8.4", 1);
    register(service, "redis", "shared", "8.4", 1);
    savePoolResource("pg-shared-in-use", PgPoolResourceState.IN_USE, "shared");

    assertThat(service.list(CATEGORY).get(0).activeSlots()).isEqualTo(1);
    assertThat(service.list("redis").get(0).activeSlots()).isZero();
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOf(ServiceUnavailableException.class);
    assertThat(
            service
                .selectAndLock("redis", null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("shared");

    assertThatThrownBy(() -> service.retireUnreportedInstance(CATEGORY, "shared", "agent-embedded"))
        .isInstanceOf(ConflictException.class);
    assertThat(service.retireUnreportedInstance("redis", "shared", "agent-embedded")).isTrue();
    assertThat(instanceStore.findByCategoryAndName("redis", "shared")).isEmpty();
  }

  private void savePoolResource(String id, PgPoolResourceState state) {
    savePoolResource(id, state, "pg-pooled");
  }

  private void savePoolResource(String id, PgPoolResourceState state, String instanceName) {
    PgPoolResourceEntity resource = new PgPoolResourceEntity();
    resource.setId(id);
    resource.setInstanceName(instanceName);
    resource.setSchemaSuffix("app");
    resource.setState(state);
    resource.setGeneration(3);
    resource.setCreatedAt(Instant.now());
    resource.setUpdatedAt(Instant.now());
    poolResourceRepository.save(resource);
  }

  @Test
  @DisplayName(
      "retireUnreportedInstance: missing row noop; zero slots delete; active slots 409 (row kept,"
          + " no health write)")
  void retireUnreportedInstance_threeBranches() {

    assertThatCode(() -> service.retireUnreportedInstance(CATEGORY, "ghost", "agent-1"))
        .doesNotThrowAnyException();

    InstanceEntity idle = new InstanceEntity();
    idle.setCategory(CATEGORY);
    idle.setName("pg-idle");
    idle.setAgentId("agent-1");
    idle.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    idle.setRegisteredAt(Instant.now());
    idle.setCapacity(10);
    instanceStore.save(idle);
    service.retireUnreportedInstance(CATEGORY, "pg-idle", "agent-1");
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-idle"))
        .as("an unreported instance with zero active slots gets its row deleted")
        .isEmpty();

    InstanceEntity busy = new InstanceEntity();
    busy.setCategory(CATEGORY);
    busy.setName("pg-busy");
    busy.setAgentId("agent-1");
    busy.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    busy.setRegisteredAt(Instant.now());
    busy.setCapacity(10);
    instanceStore.save(busy);
    slotRepository.save(fakeSlot(CATEGORY, "pg-busy"));
    assertThatThrownBy(() -> service.retireUnreportedInstance(CATEGORY, "pg-busy", "agent-1"))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("pg-busy")
        .hasMessageContaining("active slots");
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-busy"))
        .as("an unreported instance with active slots keeps its row (register rejected as a whole)")
        .isPresent();
    verify(instanceStore, never())
        .markAgentDown(eq(CATEGORY), eq("pg-busy"), anyString(), any(Instant.class), anyString());
  }

  @Test
  void retireUnreportedInstance_rejectsReadyOnlyPoolResources() {
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory(CATEGORY);
    instance.setName("pg-ready-only");
    instance.setAgentId("agent-1");
    instance.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    instance.setRegisteredAt(Instant.now());
    instance.setCapacity(10);
    instanceStore.save(instance);
    PgPoolResourceEntity ready = new PgPoolResourceEntity();
    ready.setId("ready-only");
    ready.setInstanceName("pg-ready-only");
    ready.setSchemaSuffix("app");
    ready.setState(PgPoolResourceState.READY);
    ready.setGeneration(1);
    ready.setCreatedAt(Instant.now());
    ready.setUpdatedAt(Instant.now());
    poolResourceRepository.save(ready);

    assertThatThrownBy(() -> service.retireUnreportedInstance(CATEGORY, "pg-ready-only", "agent-1"))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("pool resources");
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-ready-only")).isPresent();
  }

  @Test
  @DisplayName("retireUnreportedInstance: row taken over by another agent is left intact")
  void retireUnreportedInstance_skipsRowTakenOverByAnotherAgent() {
    InstanceEntity takenOver = new InstanceEntity();
    takenOver.setCategory(CATEGORY);
    takenOver.setName("pg-taken");
    takenOver.setAgentId("agent-2");
    takenOver.setEndpoint("jdbc:postgresql://agent2:15432/kailash");
    takenOver.setRegisteredAt(Instant.now());
    takenOver.setCapacity(10);
    instanceStore.save(takenOver);

    service.retireUnreportedInstance(CATEGORY, "pg-taken", "agent-1");

    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-taken"))
        .as("a row re-owned by another agent is not retired by the old agent")
        .isPresent()
        .hasValueSatisfying(row -> assertThat(row.getAgentId()).isEqualTo("agent-2"));
  }

  @Test
  @DisplayName("markAgentInstanceDown (5-arg): repository affected-rows passed through")
  void markAgentInstanceDown_fiveArg_passesThrough() {
    Instant now = Instant.now();
    when(instanceStore.markAgentDown(
            eq(CATEGORY), eq("pg-1"), eq("agent-1"), eq(now), eq("agent down since ... (1006)")))
        .thenReturn(1);

    assertThat(
            service.markAgentInstanceDown(
                CATEGORY, "pg-1", "agent-1", now, "agent down since ... (1006)"))
        .isOne();
  }

  @Test
  @DisplayName(
      "markAgentInstanceDownStaleDetail (5-arg): episode instant and detail passed through")
  void markAgentInstanceDownStaleDetail_passesThroughWithEpisodeInstant() {
    Instant now = Instant.now();
    when(instanceStore.markAgentDownStaleDetail(
            eq(CATEGORY), eq("pg-1"), eq("agent-1"), eq(now), eq("agent down since ... (1006)")))
        .thenReturn(1);

    assertThat(
            service.markAgentInstanceDownStaleDetail(
                CATEGORY, "pg-1", "agent-1", now, "agent down since ... (1006)"))
        .isOne();
  }

  @Test
  @DisplayName(
      "updateAgentInstanceHealthGuarded (8-arg): write values and guard pair passed through")
  void updateAgentInstanceHealthGuarded_eightArg_passesThrough() {
    when(instanceStore.updateAgentHealthGuarded(
            eq(CATEGORY),
            eq("pg-1"),
            eq("agent-1"),
            any(Instant.class),
            any(),
            eq(2),
            eq(true),
            eq(1)))
        .thenReturn(1);

    assertThat(
            service.updateAgentInstanceHealthGuarded(
                CATEGORY, "pg-1", "agent-1", Instant.now(), "agent report", 2, true, 1))
        .isOne();
  }

  @Test
  @DisplayName(
      "updateAgentInstanceHealthRecovered (8-arg): write values and guard pair passed through")
  void updateAgentInstanceHealthRecovered_eightArg_passesThrough() {
    when(instanceStore.updateAgentHealthRecovered(
            eq(CATEGORY),
            eq("pg-1"),
            eq("agent-1"),
            any(Instant.class),
            any(),
            eq(0),
            eq(false),
            eq(7)))
        .thenReturn(1);

    assertThat(
            service.updateAgentInstanceHealthRecovered(
                CATEGORY, "pg-1", "agent-1", Instant.now(), "agent report", 0, false, 7))
        .isOne();
  }

  @Test
  @DisplayName("resolveHeartbeatHealth: asymmetric debounce matrix across every branch")
  void resolveHeartbeatHealth_coversEveryBranch() {

    assertThat(InstanceService.resolveHeartbeatHealth(false, 7, true, 3))
        .satisfies(v -> assertThat(v.healthy()).isTrue())
        .satisfies(v -> assertThat(v.probeFailures()).isZero());

    assertThat(InstanceService.resolveHeartbeatHealth(true, 0, true, 3).probeFailures()).isZero();

    assertThat(InstanceService.resolveHeartbeatHealth(true, 0, false, 3))
        .satisfies(v -> assertThat(v.healthy()).isTrue())
        .satisfies(v -> assertThat(v.probeFailures()).isOne());
    assertThat(InstanceService.resolveHeartbeatHealth(true, 1, false, 3))
        .satisfies(v -> assertThat(v.healthy()).isTrue())
        .satisfies(v -> assertThat(v.probeFailures()).isEqualTo(2));

    assertThat(InstanceService.resolveHeartbeatHealth(true, 2, false, 3))
        .satisfies(v -> assertThat(v.healthy()).isFalse())
        .satisfies(v -> assertThat(v.probeFailures()).isEqualTo(3));

    assertThat(InstanceService.resolveHeartbeatHealth(false, 3, false, 3))
        .satisfies(v -> assertThat(v.healthy()).isFalse())
        .satisfies(v -> assertThat(v.probeFailures()).isEqualTo(4));

    assertThat(InstanceService.resolveHeartbeatHealth(true, 0, false, 1))
        .satisfies(v -> assertThat(v.healthy()).isFalse())
        .satisfies(v -> assertThat(v.probeFailures()).isOne());
  }

  @Test
  @DisplayName(
      "reconcileHeartbeatContexts: null/empty skip without ledger access; non-empty reconciles")
  void reconcileHeartbeatContexts_nullAndEmptySkip_nonEmptyReconciles() {
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", null);
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of());

    verify(instanceStore, never())
        .findByCategoryAndNameForUpdate(
            anyString(),
            anyString());

    verify(slotRepository, never())
        .existsByCategoryAndInstanceNameAndStatusIn(
            anyString(),
            anyString(),
            any());

    directRow(CATEGORY, "pg-1");
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-ORPHAN"));
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-ORPHAN");
            });
  }

  @Test
  @DisplayName("findOrigin: agent row resolved with agentId; null name and missing row empty")
  void findOrigin_resolvesAgentId() {
    agentRow(CATEGORY, "pg-agent-1", "agent-1");

    Optional<InstanceService.InstanceOrigin> origin = service.findOrigin(CATEGORY, "pg-agent-1");
    assertThat(origin).isPresent();
    assertThat(origin.get().agentId()).isEqualTo("agent-1");
    assertThat(origin.get().isAgent()).isTrue();

    assertThat(service.findOrigin(CATEGORY, null)).as("an instanceless slot is empty").isEmpty();
    assertThat(service.findOrigin(CATEGORY, "ghost")).as("a vanished row is empty").isEmpty();
  }

  @Test
  @DisplayName(
      "selectAndLock snapshot-pinned: unregistered pinned -> 404; unhealthy pinned -> 400"
          + " INSTANCE_UNREACHABLE")
  void selectAndLock_snapshotPinned_missingAndUnhealthy() {
    register(service, CATEGORY, "pg-a", "8.4");

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-x", null),
                    PlacementIdentity.PLATFORM))
        .as("an unregistered pinned instance -> an explicit 404, no reselection")
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_NOT_FOUND));

    instanceStore.findByCategoryAndName(CATEGORY, "pg-a").orElseThrow().setHealthy(false);
    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-a", null),
                    PlacementIdentity.PLATFORM))
        .as("an unhealthy pinned instance -> 400, no reselection")
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_UNREACHABLE));
  }

  @Test
  @DisplayName(
      "validateAgentInstance: valid passes; version/capacity/endpoint/managementUrl violations each"
          + " 400")
  void validateAgentInstance_validationChain() {

    service.validateAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        10,
        List.of("8.*", "9.*"));

    service.validateAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        17,
        List.of("8.*", "9.*"));

    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "7.0",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    10,
                    List.of("8.*", "9.*")))
        .as("version mismatch against the reported list")
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED));
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    null,
                    0,
                    List.of("8.*", "9.*")))
        .as("capacity below the lower bound")
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "8.4",
                    "http://169.254.169.254/latest/meta-data",
                    null,
                    10,
                    List.of("8.*", "9.*")))
        .as("endpoint in the link-local danger range (SSRF)")
        .isInstanceOfSatisfying(
            BadRequestException.class, e -> assertThat(e.getMessage()).contains("link-local"));
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    "http://169.254.169.254/latest/meta-data",
                    10,
                    List.of("8.*", "9.*")))
        .as("managementUrl in the link-local danger range (the second SSRF gate)")
        .isInstanceOfSatisfying(
            BadRequestException.class, e -> assertThat(e.getMessage()).contains("link-local"));
  }

  private void directRow(String category, String name) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    instanceStore.save(entity);
  }

  private void agentRow(String category, String name, String agentId) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setAgentId(agentId);
    entity.setEndpoint("jdbc:postgresql://agent:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    entity.setHealthy(true);
    instanceStore.save(entity);
  }

  private void persistSlotOnInstance(String... resourceNames) {
    for (String resourceName : resourceNames) {
      SlotEntity slot = fakeSlot(CATEGORY, "pg-1");
      slot.setSlotId("slot-" + resourceName);
      slot.setResourceName(resourceName);
      slotRepository.save(slot);
    }
  }

  private InstanceRepository storeWithConcurrentFill(String category, String concurrentlyFilled) {
    InstanceRepository store = mock(InstanceRepository.class);

    when(store.findByCategory(category)).thenAnswer(inv -> instanceStore.findByCategory(category));
    when(store.findByCategoryAndName(category, concurrentlyFilled))
        .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, concurrentlyFilled));
    when(store.findByCategoryAndNameForUpdate(category, concurrentlyFilled))
        .thenAnswer(
            inv -> {
              slotRepository.save(fakeSlot(category, concurrentlyFilled));
              return instanceStore.findByCategoryAndName(category, concurrentlyFilled);
            });

    instanceStore.findByCategory(category).stream()
        .map(InstanceEntity::getName)
        .filter(name -> !name.equals(concurrentlyFilled))
        .forEach(
            name -> {
              when(store.findByCategoryAndName(category, name))
                  .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, name));
              when(store.findByCategoryAndNameForUpdate(category, name))
                  .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, name));
            });
    return store;
  }

  private static void register(
      InstanceService target, String category, String name, String version) {
    register(target, category, name, version, 10);
  }

  private static void register(
      InstanceService target, String category, String name, String version, int capacity) {
    target.validateAgentInstance(
        category,
        name,
        version,
        "jdbc:postgresql://localhost:15432/kailash",
        null,
        capacity,
        List.of("8.*", "9.*"));
    target.persistAgentInstance(
        category,
        name,
        version,
        "jdbc:postgresql://localhost:15432/kailash",
        null,
        capacity,
        null,
        "agent-embedded",
        "tenant-default",
        null);
  }

  private static SlotEntity fakeSlot(String category, String instanceName) {
    SlotEntity entity = new SlotEntity();
    entity.setSlotId("slot-" + UUID.randomUUID());
    entity.setCategory(category);
    entity.setResourceName("kg-" + Integer.toHexString(ThreadLocalRandom.current().nextInt()));
    entity.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    entity.setStatus(SlotStatus.PROVISIONED);
    entity.setCreatedAt(Instant.now());
    entity.setExpiresAt(Instant.now().plusSeconds(3600));
    entity.setInstanceName(instanceName);
    return entity;
  }

  private static final class StubDriver implements SlotDriver {

    private final List<String> versions;
    private final int maxCapacity;
    private final boolean requiresAdmin;
    private final boolean requiresInstances;

    StubDriver(List<String> versions, int maxCapacity) {
      this(versions, maxCapacity, true, true);
    }

    StubDriver(
        List<String> versions, int maxCapacity, boolean requiresAdmin, boolean requiresInstances) {
      this.versions = versions;
      this.maxCapacity = maxCapacity;
      this.requiresAdmin = requiresAdmin;
      this.requiresInstances = requiresInstances;
    }

    @Override
    public String categoryId() {
      return CATEGORY;
    }

    @Override
    public List<String> supportedVersions() {
      return versions;
    }

    @Override
    public boolean requiresInstances() {
      return requiresInstances;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return requiresAdmin;
    }

    @Override
    public int maxCapacity() {
      return maxCapacity;
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      throw new UnsupportedOperationException(
          "stub driver: probeInstanceHealth not used in this test");
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: acquire not used in this test");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: acquireWithSnapshot not used in this test");
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreSameNamespace not used in this test");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreSameNamespace not used in this test");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreCrossNamespace not used in this test");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreCrossNamespace not used in this test");
    }

    @Override
    public java.util.OptionalInt pickResourceSlot(
        java.util.Collection<String> existingResourceNames) {
      return java.util.OptionalInt.empty();
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException("stub driver: provision not used in this test");
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: deprovision not used in this test");
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: snapshot not used in this test");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("stub driver: probeHealth not used in this test");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("stub driver: probeLogs not used in this test");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("stub driver: probeStats not used in this test");
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {

    }
  }

  static final class PgStubSpecModule implements SpecModule {

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return PgStubSlotSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return PgConnection.class;
    }

    @Override
    public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

      return Map.of();
    }

    @Override
    public String description() {
      return "engine UT stub registration for postgresql";
    }

    @Override
    public String usage() {
      return "UT fixture only";
    }
  }

  static final class RedisStubSpecModule implements SpecModule {

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return RedisStubSlotSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return ResourceConnection.class;
    }

    @Override
    public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {
      return Map.of();
    }

    @Override
    public String description() {
      return "engine UT stub registration for redis";
    }

    @Override
    public String usage() {
      return "UT fixture only";
    }
  }

  @JsonTypeName("redis")
  abstract static class RedisStubSlotSpec extends SlotSpec {}

  @JsonTypeName("postgresql")
  abstract static class PgStubSlotSpec extends SlotSpec {}

  @Test
  @DisplayName("register: managementUrl passes EndpointGuard and persists")
  void registerWithManagementUrl() {
    service.validateAgentInstance(
        CATEGORY,
        "pg-mgmt",
        "8.4",
        "jdbc:postgresql://localhost:15432/kailash",
        "http://localhost:18888/management",
        10,
        List.of("8.*", "9.*"));
    service.persistAgentInstance(
        CATEGORY,
        "pg-mgmt",
        "8.4",
        "jdbc:postgresql://localhost:15432/kailash",
        "http://localhost:18888/management",
        10,
        List.of("8.*", "9.*"),
        "agent-embedded",
        "tenant-default",
        null);
    assertThat(service.findOrigin(CATEGORY, "pg-mgmt")).isPresent();
  }

  @Test
  @DisplayName(
      "selectAndLock: pinned full instance -> SLOT-1015 with snapshot-pinned message segment")
  void selectAndLockPinnedFullInstanceMessage() {
    register(service, CATEGORY, "pg-1", "8.4", 1);
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-1", "agent-embedded"),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage()).contains("snapshot-pinned instance pg-1 full");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: concurrent fill exhausts the sole candidate -> SLOT-1015 message without"
          + " pinned segment")
  void selectAndLockConcurrentFillExhaustsSoleCandidate() {
    register(service, CATEGORY, "pg-only", "8.4", 1);
    InstanceService overMockStore =
        new InstanceService(
            storeWithConcurrentFill(CATEGORY, "pg-only"),
            specModules,
            slotRepository,
            poolResourceRepository,
            groupRepository,
            enablement,
            StubPlacementInputs.over(slotRepository, poolResourceRepository),
            StubPlacementInputs.lenientTenantRegistry());

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage())
                  .contains("all capacity of category " + CATEGORY + " is in use")
                  .doesNotContain("snapshot-pinned");
            });
  }

  @Test
  @DisplayName("findOrigin: blank-agentId broken row -> origin present but not agent-routed")
  void findOrigin_blankAgentIdRowIsNotAgent() {
    agentRow(CATEGORY, "pg-broken", null);

    Optional<InstanceService.InstanceOrigin> origin = service.findOrigin(CATEGORY, "pg-broken");
    assertThat(origin).isPresent();
    assertThat(origin.get().agentId()).isNull();
    assertThat(origin.get().isAgent()).isFalse();
  }

  @Test
  @DisplayName(
      "selectAndLock: group bound to a vanished instance -> pin survives narrowing, placement"
          + " rejects GROUP_BOUND_UNAVAILABLE")
  void selectAndLockGroupBoundToVanishedInstance() {
    bindGroup(CATEGORY, "pg-gone", "tenant-1", "alice", "alicepw");

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY, null, "alice", null, new PlacementIdentity("tenant-1", null)))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT));
  }
}
