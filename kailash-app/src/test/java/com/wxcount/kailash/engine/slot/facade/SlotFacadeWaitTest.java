/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ServiceUnavailableException;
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
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeWaitTest {

  private static final String CATEGORY = "engine-test";
  private static final String OCCUPIER_ID = "seed-occupier";

  private static final String ACQUIRER_ID = "u1";

  private SlotRepository slotStore;
  private InstanceRepository instanceStore;
  private SlotWaitProperties waitProperties;
  private AtomicInteger sleepCount;
  private SlotDriver driver;

  private KailashMetrics metrics;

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
    waitProperties = new SlotWaitProperties();
    sleepCount = new AtomicInteger();
    driver = mock(SlotDriver.class);
    registerCapacityOneInstance();
    seedOccupier();
  }

  private SlotFacade newFacade(Sleeper sleeper, boolean emptyPool) {
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(driver.requiresInstances()).thenReturn(true);
    InstanceRepository pool = emptyPool ? LoopbackRepositories.instanceRepository() : instanceStore;
    CategoryEnablement enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());

    InstanceService instanceService =
        new InstanceService(
            pool,
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            StubPlacementInputs.lenientPoolRepository(),
            org.mockito.Mockito.mock(CredentialGroupRepository.class),
            enablement,
            StubPlacementInputs.over(slotStore),
            StubPlacementInputs.lenientTenantRegistry());
    SlotService service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            enablement,
            new SlotTimeoutProperties(),
            instanceService,
            pool,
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
    metrics = mock(KailashMetrics.class);
    SlotFacade facade =
        new SlotFacade(
            service,
            instanceService,
            waitProperties,
            sleeper,
            self::get,
            metrics,
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    self.set(facade);
    return facade;
  }

  private void registerCapacityOneInstance() {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName("pg-a");
    entity.setEndpoint("jdbc:postgresql://pg-a:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(1);
    instanceStore.save(entity);
  }

  private void seedOccupier() {
    SlotEntity occupier = new SlotEntity();
    occupier.setSlotId(OCCUPIER_ID);
    occupier.setCategory(CATEGORY);
    occupier.setInstanceName("pg-a");
    occupier.setResourceName("occupied-1");
    occupier.setStatus(SlotStatus.ALLOCATED);
    occupier.setOwner("u1");
    occupier.setCreatedAt(Instant.now());
    occupier.setExpiresAt(Instant.now().plusSeconds(3600));
    slotStore.save(occupier);
  }

  private static AcquireRequest waitRequest() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-wait", null);
    spec.setTimeoutSeconds(600);
    return new AcquireRequest(spec, WhenFull.WAIT);
  }

  @Test
  @DisplayName(
      "WAIT: retries on NO_CAPACITY and succeeds after capacity is freed by another thread")
  void waitRetriesThenSucceeds() throws Exception {
    CountDownLatch firstSleep = new CountDownLatch(1);
    SlotFacade facade =
        newFacade(
            d -> {
              sleepCount.incrementAndGet();
              firstSleep.countDown();
            },
            false);
    successfulAcquire();

    AtomicBoolean reachedFirstSleep = new AtomicBoolean(false);
    Thread releaser =
        new Thread(
            () -> {
              try {
                reachedFirstSleep.set(firstSleep.await(10, TimeUnit.SECONDS));
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              AuthContext.set("u1", "test-user", UserRole.USER);
              try {

                facade.release(OCCUPIER_ID);
              } finally {
                AuthContext.clear();
              }
            });
    releaser.start();
    try {
      Slot out = facade.acquireWithWait(waitRequest(), ACQUIRER_ID);

      assertThat(out.slotId()).isNotEqualTo(OCCUPIER_ID);
      assertThat(out.status()).isEqualTo(SlotStatus.ALLOCATED);
      assertThat(sleepCount.get())
          .as("WAIT must poll at least once before success")
          .isGreaterThanOrEqualTo(1);
      assertThat(slotStore.findAll())
          .as("occupier returned, only the newly acquired slot remains")
          .hasSize(1);
    } finally {
      releaser.join(10_000);
    }
    assertThat(reachedFirstSleep.get()).as("WAIT loop must reach its first poll sleep").isTrue();
  }

  @Test
  void waitTimeoutBeforeFirstAttemptHasNoLastFailure() {
    waitProperties.setWaitTimeout(Duration.ofNanos(-1));
    SlotFacade facade = newFacade(ignored -> {}, false);

    assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getCause()).isNull();
            });
  }

  @Test
  @DisplayName("WAIT: timeout throws NO_CAPACITY with wait timeout and duration in message")
  void waitTimeoutThrowsWithElapsed() {
    waitProperties.setWaitTimeout(Duration.ofMillis(80));
    waitProperties.setWaitPollInterval(Duration.ofMillis(10));

    SlotFacade facade = newFacade(Thread::sleep, false);

    long start = System.nanoTime();
    assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage())
                  .contains("wait timeout")
                  .contains(Duration.ofMillis(80).toString());
              assertThat(e.getCause())
                  .as("timeout carries the last NO_CAPACITY as cause")
                  .isInstanceOf(ServiceUnavailableException.class);
            });
    assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis())
        .as("WAIT must give up at the deadline, not meaningfully earlier")
        .isGreaterThanOrEqualTo(80);
    assertThat(slotStore.findAll())
        .as("no residue from any failed WAIT attempt")
        .hasSize(1);
  }

  @Test
  @DisplayName("WAIT: does not retry other 503 (NO_AVAILABLE_INSTANCE propagates immediately)")
  void waitDoesNotRetryOther503() {
    slotStore.deleteById(OCCUPIER_ID);
    SlotFacade facade = newFacade(d -> sleepCount.incrementAndGet(), true);

    assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE));
    assertThat(sleepCount.get())
        .as("non-capacity 503 must not enter the retry loop (zero polls)")
        .isZero();
    assertThat(slotStore.findAll()).as("no slot persisted on NO_AVAILABLE_INSTANCE").isEmpty();
  }

  @Test
  @DisplayName("acquire entry: reads AuthContext owner and delegates to the WAIT orchestration")
  void acquireEntryDelegatesWithAuthContextOwner() {
    successfulAcquire();
    SlotFacade facade = newFacade(d -> {}, false);

    AuthContext.set("u1", "test-user", UserRole.USER);
    facade.release(OCCUPIER_ID);
    AuthContext.set("7", "it-runner", UserRole.USER);

    Slot out = facade.acquire(waitRequest());

    assertThat(out.slotId()).isNotEqualTo(OCCUPIER_ID);
    assertThat(out.status()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slotStore.findAll())
        .as("occupier returned, only the newly acquired slot remains")
        .hasSize(1);

    verify(metrics).recordAcquire(longThat(d -> d >= 0L && d < 60_000L));
  }

  @Test
  void waitRetriesCredentialGroupInProgressWithoutDeprovision() {
    CredentialGroupInProgressException inProgress =
        new CredentialGroupInProgressException(17L, "slot-b");
    when(driver.acquire(any(ShellRequest.class)))
        .thenThrow(inProgress)
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));
    SlotFacade facade = newFacade(d -> sleepCount.incrementAndGet(), false);
    releaseCapacity(facade);

    Slot out = facade.acquireWithWait(waitRequest(), ACQUIRER_ID);

    assertThat(out.status()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(sleepCount.get()).isEqualTo(1);
    verify(driver, never()).deprovision(any());
    assertThat(slotStore.findAll()).hasSize(1);
    assertThat(slotStore.findAll().get(0).getSlotId()).isEqualTo(out.slotId());
  }

  @Test
  void waitSkipsDeprovisionForRemoteReconstructedInProgress() {
    CredentialGroupInProgressException remoteFailure =
        new CredentialGroupInProgressException(
            SlotErrorCode.SLOT_TRANSITIONAL, "credential group 17 is creating or releasing");
    when(driver.acquire(any(ShellRequest.class)))
        .thenThrow(remoteFailure)
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));
    SlotFacade facade = newFacade(d -> sleepCount.incrementAndGet(), false);
    releaseCapacity(facade);

    Slot out = facade.acquireWithWait(waitRequest(), ACQUIRER_ID);

    assertThat(out.status()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(sleepCount.get()).isEqualTo(1);
    verify(driver, never()).deprovision(any());
    assertThat(slotStore.findAll()).hasSize(1);
  }

  @Test
  void waitTimesOutOnPersistentCredentialGroupInProgress() {
    waitProperties.setWaitTimeout(Duration.ofMillis(80));
    waitProperties.setWaitPollInterval(Duration.ofMillis(10));
    AtomicInteger attempts = new AtomicInteger();
    AtomicReference<CredentialGroupInProgressException> last = new AtomicReference<>();
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> {
              attempts.incrementAndGet();
              CredentialGroupInProgressException failure =
                  new CredentialGroupInProgressException(17L, "slot-b");
              last.set(failure);
              throw failure;
            });
    SlotFacade facade = newFacade(Thread::sleep, false);
    releaseCapacity(facade);

    assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getCause()).isSameAs(last.get());
              assertThat(e.getMessage()).doesNotContain("capacity still full");
            });
    assertThat(attempts.get()).isGreaterThan(1);
    verify(driver, never()).deprovision(any());
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  void waitDoesNotRetryOtherConflict() {
    ConflictException failure =
        new ConflictException(SlotErrorCode.SLOT_STATE_CONFLICT, "state conflict");
    when(driver.acquire(any(ShellRequest.class))).thenThrow(failure);
    SlotFacade facade = newFacade(d -> sleepCount.incrementAndGet(), false);
    releaseCapacity(facade);

    assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID)).isSameAs(failure);
    assertThat(sleepCount.get()).isZero();
    verify(driver).acquire(any(ShellRequest.class));
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  void waitRetriesOtherTransitionalButStillDeprovisions() {
    ConflictException failure =
        new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "snapshot pending");
    when(driver.acquire(any(ShellRequest.class)))
        .thenThrow(failure)
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));
    SlotFacade facade =
        newFacade(
            d -> {
              assertThat(slotStore.findAll())
                  .as("failed attempt row must be deleted")
                  .extracting(SlotEntity::getSlotId)
                  .isEmpty();
              sleepCount.incrementAndGet();
            },
            false);
    releaseCapacity(facade);

    assertThat(facade.acquireWithWait(waitRequest(), ACQUIRER_ID).status())
        .isEqualTo(SlotStatus.ALLOCATED);
    assertThat(sleepCount.get()).isEqualTo(1);
    verify(driver).deprovision(any());
    assertThat(slotStore.findAll()).hasSize(1);
  }

  @Test
  void waitRestoresInterruptAndRethrowsLastTransitional() {
    ConflictException failure =
        new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "snapshot pending");
    when(driver.acquire(any(ShellRequest.class))).thenThrow(failure);
    SlotFacade facade =
        newFacade(
            d -> {
              throw new InterruptedException("stop");
            },
            false);
    releaseCapacity(facade);

    try {
      assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
          .isSameAs(failure);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
      assertThat(sleepCount.get()).isZero();
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void waitRestoresInterruptAndRethrowsLastNoCapacity() {
    SlotFacade facade =
        newFacade(
            d -> {
              throw new InterruptedException("stop");
            },
            false);

    try {
      assertThatThrownBy(() -> facade.acquireWithWait(waitRequest(), ACQUIRER_ID))
          .isInstanceOfSatisfying(
              ServiceUnavailableException.class,
              e -> {
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              });
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
      assertThat(sleepCount.get()).isZero();
      assertThat(slotStore.findAll()).hasSize(1);
    } finally {
      Thread.interrupted();
    }
  }

  private void successfulAcquire() {
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null,
                    inv.getArgument(0, ShellRequest.class).resourceName(),
                    new EngineTestConnection()));
  }

  private void releaseCapacity(SlotFacade facade) {
    AuthContext.set("u1", "test-user", UserRole.USER);
    try {
      facade.release(OCCUPIER_ID);
    } finally {
      AuthContext.set("7", "it-runner", UserRole.USER);
      clearInvocations(driver);
    }
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }
}
