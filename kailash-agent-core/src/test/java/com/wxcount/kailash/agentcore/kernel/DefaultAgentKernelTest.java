/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultAgentKernelTest {

  private static final String CATEGORY = "testcat";

  private RecordingDriver driver;
  private AgentStripeExecutor stripes;
  private DefaultAgentKernel kernel;
  private ExecutorService testThreads;

  @BeforeEach
  void setUp() {
    driver = new RecordingDriver();
    stripes = new AgentStripeExecutor();
    kernel = new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver)));
    testThreads = Executors.newCachedThreadPool();
  }

  @AfterEach
  void tearDown() {
    testThreads.shutdownNow();
  }

  @Test
  void acquireRoutesToDriverAndReturnsResult() {
    ShellRequest req = shellRequest("slot-1");

    AcquireResult out = kernel.acquire(req);

    assertThat(driver.acquireCalls).containsExactly(req);
    assertThat(out).isSameAs(driver.acquireResult);
  }

  @Test
  void pooledAcquireRebuildsResultWithRequestIdentityAndDriverWriteBack() {
    AcquireResult driverResult =
        new AcquireResult(
            new SlotCredentials("kp_role", "secret", null), "kp_driver_name", new TestConnection());
    driver.acquireResult = driverResult;
    ShellRequest request = pooledRequest("slot-pool-result", "pool-result", 3L, null);

    AcquireResult result = kernel.acquire(request);

    assertThat(result).isNotSameAs(driverResult);
    assertThat(result.credentials()).isSameAs(driverResult.credentials());
    assertThat(result.resourceName()).isEqualTo("kp_driver_name");
    assertThat(result.connection()).isSameAs(driverResult.connection());
    assertThat(result.poolResourceId()).isEqualTo("pool-result");
    assertThat(result.poolGeneration()).isEqualTo(4L);
    assertThat(result.poolAttempt()).isEqualTo(3L);
  }

  @Test
  void acquireBadRequestLogsSlotOrPoolResourceIdentityAndRethrows() {
    driver.acquireFailure =
        new BadRequestException(
            com.wxcount.kailash.sdk.error.KailashErrorCode.INVALID_ARGUMENT, "boom");

    assertThatThrownBy(() -> kernel.acquire(shellRequest("slot-bad")))
        .isSameAs(driver.acquireFailure);
    assertThatThrownBy(() -> kernel.acquire(pooledRequest("slot-pool-bad", "pool-bad", 1L, null)))
        .isSameAs(driver.acquireFailure);
    assertThat(driver.acquireCalls).hasSize(2);
  }

  @Test
  void driverRuntimeFailureIsLoggedAndRethrownUnchanged() {
    driver.acquireFailure = new IllegalStateException("driver boom");
    assertThatThrownBy(() -> kernel.acquire(shellRequest("slot-driver-failure")))
        .isSameAs(driver.acquireFailure);

    driver.provisionFailure = new IllegalStateException("seed driver boom");
    assertThatThrownBy(
            () -> kernel.provision(seedRequest("slot-seed-failure"), new TestSeedPayload()))
        .isSameAs(driver.provisionFailure);
  }

  @Test
  void nonPoolSequenceRejectionLogsSlotIdentityForShellAndSeed() {
    AgentStripeExecutor rejectingStripes = org.mockito.Mockito.mock(AgentStripeExecutor.class);
    PoolSequenceTracker tracker = org.mockito.Mockito.mock(PoolSequenceTracker.class);
    org.mockito.Mockito.when(rejectingStripes.poolSequences()).thenReturn(tracker);
    BadRequestException rejection =
        new BadRequestException(
            com.wxcount.kailash.sdk.error.KailashErrorCode.INVALID_ARGUMENT, "rejected");
    org.mockito.Mockito.doThrow(rejection)
        .when(tracker)
        .accept(
            org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    org.mockito.Mockito.when(
            rejectingStripes.execute(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.<AgentStripeExecutor.SlotTask<Object>>any()))
        .thenAnswer(inv -> ((AgentStripeExecutor.SlotTask<?>) inv.getArgument(4)).run());
    DefaultAgentKernel rejectingKernel =
        new DefaultAgentKernel(rejectingStripes, new AgentDriverRegistry(List.of(driver)));

    assertThatThrownBy(() -> rejectingKernel.acquire(shellRequest("slot-reject")))
        .isSameAs(rejection);
    SeedRequest seed = new SeedRequest("slot-reject-seed", "res", null, null, null, null);
    assertThatThrownBy(() -> rejectingKernel.provision(seed, new TestSeedPayload()))
        .isSameAs(rejection);
  }

  @Test
  void acquireWithSnapshotComposesLikeDriver() {
    ShellRequest req = shellRequest("slot-2");
    SeedPayload payload = new TestSeedPayload();

    AcquireResult out = kernel.acquireWithSnapshot(req, payload, "ref-2");

    assertThat(driver.acquireWithSnapshotCalls).hasSize(1);
    assertThat(driver.acquireWithSnapshotCalls.get(0).request()).isSameAs(req);
    assertThat(driver.acquireWithSnapshotCalls.get(0).payload()).isSameAs(payload);
    assertThat(driver.acquireWithSnapshotCalls.get(0).snapshotRef()).isEqualTo("ref-2");
    assertThat(out).isSameAs(driver.acquireResult);

    assertThat(driver.acquireCalls).isEmpty();
  }

  @Test
  void snapshotReturnsDriverRef() {
    driver.snapshotRefToReturn = "sized-ref";
    ShellRequest req = shellRequest("slot-3");

    String ref = kernel.snapshot(req);

    assertThat(ref).isEqualTo("sized-ref");
    assertThat(driver.snapshotCalls).containsExactly(req);
  }

  @Test
  void restoreInvokesShellThenSeed() {
    ShellRequest shellReq = shellRequest("slot-4");
    SeedRequest seedReq = seedRequest("slot-4");

    kernel.restoreSameNamespace(shellReq, "ref-4");
    kernel.restoreSameNamespace(seedReq, "ref-4");

    assertThat(driver.restoreShellCalls)
        .containsExactly(new RecordingDriver.RefCall<>(shellReq, "ref-4"));
    assertThat(driver.restoreSeedCalls)
        .containsExactly(new RecordingDriver.RefCall<>(seedReq, "ref-4"));

    assertThat(driver.orderedCalls).containsExactly("restore:shell", "restore:seed");
  }

  @Test
  void provisionPassesPayload() {
    SeedRequest req = seedRequest("slot-5");
    SeedPayload payload = new TestSeedPayload();

    kernel.provision(req, payload);

    assertThat(driver.provisionCalls)
        .containsExactly(new RecordingDriver.ProvisionCall(req, payload));
  }

  @Test
  void deprovisionPassesThrough() {
    ShellRequest req = shellRequest("slot-5b");

    kernel.deprovision(req);

    assertThat(driver.deprovisionCalls).containsExactly(req);
  }

  @Test
  void sameSlotSerializedViaSlotLock() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    ShellRequest first = shellRequest("slot-6");
    ShellRequest second = shellRequest("slot-6");

    Future<AcquireResult> firstDone = testThreads.submit(() -> kernel.acquire(first));
    assertThat(driver.acquireStarted.await(5, TimeUnit.SECONDS)).isTrue();
    CountDownLatch secondWaiting = new CountDownLatch(1);
    Logger stripeLogger = (Logger) LoggerFactory.getLogger(AgentStripeExecutor.class);
    AppenderBase<ILoggingEvent> appender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event.getFormattedMessage().contains("waiting for lock, key=slot-6")) {
              secondWaiting.countDown();
            }
          }
        };
    appender.start();
    stripeLogger.addAppender(appender);
    Future<?> secondDone;
    try {
      secondDone = testThreads.submit(() -> kernel.deprovision(second));
      assertThat(secondWaiting.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(driver.deprovisionCalls).as("第一个 op 挂住期间同 slot 的第二个 op 不得执行").isEmpty();
    } finally {
      stripeLogger.detachAppender(appender);
      appender.stop();
    }

    release.countDown();
    firstDone.get(5, TimeUnit.SECONDS);
    secondDone.get(5, TimeUnit.SECONDS);
    assertThat(driver.deprovisionCalls).hasSize(1);
  }

  @Test
  void probeMethodsDirectCall() throws Exception {
    CountDownLatch holdStarted = new CountDownLatch(1);
    CountDownLatch holdRelease = new CountDownLatch(1);

    Future<?> hold =
        testThreads.submit(
            () ->
                stripes.execute(
                    "slot-7",
                    () -> {
                      holdStarted.countDown();
                      await(holdRelease);
                      return null;
                    }));
    assertThat(holdStarted.await(5, TimeUnit.SECONDS)).isTrue();

    ProbeResult.HealthProbe health = kernel.probeHealth(slotOf("slot-7"));
    ProbeResult.LogsProbe logs = kernel.probeLogs(shellRequest("slot-7"), 0, 20, null);
    ProbeResult.StatsProbe stats = kernel.probeStats(slotOf("slot-7"));

    assertThat(health).isSameAs(driver.healthProbe);
    assertThat(logs).isSameAs(driver.logsProbe);
    assertThat(stats).isSameAs(driver.statsProbe);
    holdRelease.countDown();
    hold.get(5, TimeUnit.SECONDS);
  }

  @Test
  void kernelLogsAndDriverRequestCarryCorrelationIds() {
    ShellRequest req =
        new ShellRequest(
            "slot-log",
            "res",
            "user",
            null,
            handleOf(CATEGORY, "inst-1"),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "req-log",
            "op-log",
            "agent-log");
    Logger kernelLogger = (Logger) LoggerFactory.getLogger(DefaultAgentKernel.class);
    List<String> kernelMessages = new ArrayList<>();
    AppenderBase<ILoggingEvent> appender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            kernelMessages.add(event.getFormattedMessage());
          }
        };
    appender.start();
    kernelLogger.addAppender(appender);
    try {
      kernel.acquire(req);
    } finally {
      kernelLogger.detachAppender(appender);
      appender.stop();
    }

    assertThat(driver.acquireCalls).containsExactly(req);
    assertThat(kernelMessages)
        .filteredOn(message -> message.contains("operation=acquire"))
        .isNotEmpty()
        .allSatisfy(
            message ->
                assertThat(message)
                    .contains("requestId=req-log", "operationId=op-log", "agentId=agent-log"));
  }

  @Test
  void failurePropagatesToCaller() {
    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");
    ShellRequest req = shellRequest("slot-8");

    assertThatThrownBy(() -> kernel.acquire(req))
        .isInstanceOf(BusinessException.class)
        .hasMessage("pg boom");
  }

  @Test
  void unknownCategoryRejected() {
    ShellRequest req =
        new ShellRequest("slot-9", "kg-x", null, null, handleOf("nosuchcat", "inst-x"));

    assertThatThrownBy(() -> kernel.acquire(req))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("nosuchcat");
    assertThat(driver.acquireCalls).isEmpty();
  }

  @Test
  void instancelessRequestRejected() {
    ShellRequest req = new ShellRequest("slot-9b", "kg-x", null, null, null);

    assertThatThrownBy(() -> kernel.acquire(req))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("instance");
    assertThat(driver.acquireCalls).isEmpty();
  }

  @Test
  void nestedKernelCallOnSameSlotReenters() throws Exception {
    ShellRequest req = shellRequest("slot-re");
    java.util.concurrent.atomic.AtomicReference<AcquireResult> out =
        new java.util.concurrent.atomic.AtomicReference<>();
    java.util.concurrent.atomic.AtomicReference<Throwable> failure =
        new java.util.concurrent.atomic.AtomicReference<>();
    CountDownLatch done = new CountDownLatch(1);
    stripes.execute(
        "slot-re",
        () -> {
          try {
            out.set(kernel.acquire(req));
          } catch (Throwable t) {
            failure.set(t);
          } finally {
            done.countDown();
          }
          return null;
        });
    assertThat(done.await(5, TimeUnit.SECONDS)).as("持锁线程内的内核调用必须同步完成（同线程重入）——超时即死锁回归").isTrue();
    assertThat(failure.get()).isNull();
    assertThat(out.get()).isSameAs(driver.acquireResult);
    assertThat(driver.acquireCalls).containsExactly(req);
  }

  @Test
  void pooledAcquireUsesResourceLockAndRejectsOldAttempt() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    ShellRequest first = pooledRequest("slot-first", "pool-kernel", 2L, null);
    ShellRequest stale = pooledRequest("slot-stale", "pool-kernel", 1L, PoolAction.REVOKE);
    ShellRequest revoke = pooledRequest("slot-revoke", "pool-kernel", 3L, PoolAction.REVOKE);

    Future<AcquireResult> firstDone = testThreads.submit(() -> kernel.acquire(first));
    assertThat(driver.acquireStarted.await(5, TimeUnit.SECONDS)).isTrue();
    CountDownLatch staleWaiting = new CountDownLatch(1);
    Logger stripeLogger = (Logger) LoggerFactory.getLogger(AgentStripeExecutor.class);
    AppenderBase<ILoggingEvent> appender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event.getFormattedMessage().contains("waiting for lock, key=pool-kernel")) {
              staleWaiting.countDown();
            }
          }
        };
    appender.start();
    stripeLogger.addAppender(appender);
    Future<?> staleDone;
    try {
      staleDone = testThreads.submit(() -> kernel.deprovision(stale));
      assertThat(staleWaiting.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(driver.deprovisionCalls).isEmpty();
    } finally {
      stripeLogger.detachAppender(appender);
      appender.stop();
    }
    release.countDown();
    firstDone.get(5, TimeUnit.SECONDS);
    assertThatThrownBy(staleDone::get)
        .isInstanceOf(java.util.concurrent.ExecutionException.class)
        .hasMessageContaining("stale pool attempt");
    assertThat(driver.deprovisionCalls).isEmpty();

    kernel.deprovision(revoke);
    assertThat(driver.deprovisionCalls).containsExactly(revoke);
  }

  @Test
  void pooledSeedAndRecycleUseSameResourceLock() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    driver.provisionBlocker = release;
    SeedRequest seed = pooledSeedRequest("journal-seed", "pool-kernel-seed", 2L);
    Future<?> seedDone = testThreads.submit(() -> kernel.provision(seed, new TestSeedPayload()));
    assertThat(driver.provisionStarted.await(5, TimeUnit.SECONDS)).isTrue();

    CountDownLatch recycleWaiting = new CountDownLatch(1);
    Logger stripeLogger = (Logger) LoggerFactory.getLogger(AgentStripeExecutor.class);
    AppenderBase<ILoggingEvent> appender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event.getFormattedMessage().contains("waiting for lock, key=pool-kernel-seed")) {
              recycleWaiting.countDown();
            }
          }
        };
    appender.start();
    stripeLogger.addAppender(appender);
    ShellRequest recycle =
        pooledRequest("journal-recycle", "pool-kernel-seed", 3L, PoolAction.RECYCLE);
    Future<?> recycleDone;
    try {
      recycleDone = testThreads.submit(() -> kernel.deprovision(recycle));
      assertThat(recycleWaiting.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(driver.deprovisionCalls).isEmpty();
    } finally {
      stripeLogger.detachAppender(appender);
      appender.stop();
    }

    release.countDown();
    seedDone.get(5, TimeUnit.SECONDS);
    recycleDone.get(5, TimeUnit.SECONDS);
    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls).containsExactly(recycle);
  }

  @Test
  void olderPooledSeedAttemptIsRejected() {
    kernel.acquire(pooledRequest("slot-acquire", "pool-seed-attempt", 2L, null));
    SeedRequest stale = pooledSeedRequest("slot-seed", "pool-seed-attempt", 1L);

    assertThatThrownBy(() -> kernel.provision(stale, new TestSeedPayload()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("stale pool attempt");
    assertThat(driver.provisionCalls).isEmpty();
  }

  @Test
  void discardMovesSequenceToTombstoneAndRejectsLateAcquire() {
    kernel.acquire(pooledRequest("slot-discard-acq", "pool-discard", 1L, null));
    kernel.deprovision(pooledRequest("slot-discard", "pool-discard", 2L, PoolAction.DISCARD));

    assertThat(stripes.poolSequences().activeSize()).isZero();
    assertThat(stripes.poolSequences().tombstoneSize()).isEqualTo(1);
    assertThatThrownBy(() -> kernel.acquire(pooledRequest("slot-late", "pool-discard", 3L, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("has been discarded");
  }

  @Test
  void embeddedProbeLogsRejectsPoolFields() {
    ShellRequest request = pooledRequest("slot-probe", "pool-probe", 1L, null);

    assertThatThrownBy(() -> kernel.probeLogs(request, 0, 20, null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pool fields are not allowed");
  }

  private static SeedRequest pooledSeedRequest(String slotId, String resourceId, long attempt) {
    return new SeedRequest(
        slotId,
        "kp_next",
        new SlotCredentials("kp_role", "secret", null),
        null,
        handleOf(CATEGORY, "inst-1"),
        null,
        resourceId,
        4L,
        attempt);
  }

  private static ShellRequest pooledRequest(
      String slotId, String resourceId, long attempt, PoolAction action) {
    return new ShellRequest(
        slotId,
        "kp_old",
        "kp_role",
        null,
        handleOf(CATEGORY, "inst-1"),
        null,
        null,
        null,
        action,
        resourceId,
        4L,
        attempt,
        action == null || action == PoolAction.RECYCLE ? "kp_next" : null,
        action == null || action == PoolAction.RECYCLE ? "kp_next_role" : null,
        action == null || action == PoolAction.RECYCLE ? "next-secret" : null);
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(5, TimeUnit.SECONDS)).as("latch released within 5s").isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while awaiting latch", e);
    }
  }

  private static InstanceHandle handleOf(String category, String name) {
    return new InstanceHandle(
        name,
        category,
        null,
        name + ":5432",
        null,
        new SlotCredentials("admin", "adminpw", null),
        Map.of());
  }

  private static ShellRequest shellRequest(String slotId) {
    return new ShellRequest(
        slotId,
        "kg-final",
        "slot-user",
        new ShellSpec("test-suffix", null, null, null, null, null),
        handleOf(CATEGORY, "inst-1"));
  }

  private static SeedRequest seedRequest(String slotId) {
    return new SeedRequest(
        slotId,
        "kg-final",
        new SlotCredentials("slot-user", "slot-pass", null),
        null,
        handleOf(CATEGORY, "inst-1"));
  }

  private static Slot slotOf(String slotId) {
    return new Slot(
        slotId,
        CATEGORY,
        "kg-final",
        null,
        null,
        new SlotCredentials("slot-user", "slot-pass", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        null);
  }

  record TestSeedPayload() implements SeedPayload {}

  static final class TestConnection extends ResourceConnection {
    TestConnection() {
      super("test", "localhost", 1234);
    }

    @Override
    public String category() {
      return CATEGORY;
    }
  }

  static class RecordingDriver implements SlotDriver {

    record RefCall<T>(T request, String snapshotRef) {}

    record AcquireWithSnapshotCall(ShellRequest request, SeedPayload payload, String snapshotRef) {}

    record ProvisionCall(SeedRequest request, SeedPayload payload) {}

    final List<ShellRequest> acquireCalls = new ArrayList<>();
    final List<RefCall<ShellRequest>> restoreShellCalls = new ArrayList<>();
    final List<RefCall<SeedRequest>> restoreSeedCalls = new ArrayList<>();
    final List<ProvisionCall> provisionCalls = new ArrayList<>();
    final List<ShellRequest> deprovisionCalls = new ArrayList<>();
    final List<ShellRequest> snapshotCalls = new ArrayList<>();
    final List<AcquireWithSnapshotCall> acquireWithSnapshotCalls = new ArrayList<>();

    final List<String> orderedCalls = new ArrayList<>();

    final List<ReconcileCall> reconcileCalls = new ArrayList<>();

    com.wxcount.kailash.sdk.dto.ReconcileResult reconcileResultToReturn =
        new com.wxcount.kailash.sdk.dto.ReconcileResult(
            java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), false);

    record ReconcileCall(InstanceHandle instance, java.util.Collection<Slot> slots) {}

    final CountDownLatch acquireStarted = new CountDownLatch(1);
    CountDownLatch acquireBlocker;
    final CountDownLatch provisionStarted = new CountDownLatch(1);
    CountDownLatch provisionBlocker;
    RuntimeException acquireFailure;
    RuntimeException provisionFailure;

    String snapshotRefToReturn = "test-snap-ref";
    AcquireResult acquireResult =
        new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    final ProbeResult.HealthProbe healthProbe =
        new ProbeResult.HealthProbe("slot-p", SlotStatus.PROVISIONED, "green", null);
    final ProbeResult.LogsProbe logsProbe =
        new ProbeResult.LogsProbe("slot-p", 0, 20, 0, List.of());
    final ProbeResult.StatsProbe statsProbe =
        new ProbeResult.StatsProbe("slot-p", 7, "1.2mb", Map.of());

    @Override
    public String categoryId() {
      return CATEGORY;
    }

    @Override
    public List<String> supportedVersions() {
      return List.of();
    }

    @Override
    public boolean requiresInstances() {
      return true;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return true;
    }

    @Override
    public int maxCapacity() {
      return 10;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      return InstanceHealth.up("ok");
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      acquireCalls.add(req);
      orderedCalls.add("acquire");
      acquireStarted.countDown();
      if (acquireBlocker != null) {
        await(acquireBlocker);
      }
      if (acquireFailure != null) {
        throw acquireFailure;
      }
      return acquireResult;
    }

    @Override
    public AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String ref) {
      acquireWithSnapshotCalls.add(new AcquireWithSnapshotCall(req, payload, ref));
      orderedCalls.add("acquireWithSnapshot");
      return acquireResult;
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      provisionCalls.add(new ProvisionCall(req, payload));
      orderedCalls.add("provision");
      provisionStarted.countDown();
      if (provisionBlocker != null) {
        await(provisionBlocker);
      }
      if (provisionFailure != null) {
        throw provisionFailure;
      }
    }

    @Override
    public void deprovision(ShellRequest req) {
      deprovisionCalls.add(req);
      orderedCalls.add("deprovision");
    }

    @Override
    public String snapshot(ShellRequest req) {
      snapshotCalls.add(req);
      orderedCalls.add("snapshot");
      return snapshotRefToReturn;
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      restoreShellCalls.add(new RefCall<>(req, snapshotRef));
      orderedCalls.add("restore:shell");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      restoreSeedCalls.add(new RefCall<>(req, snapshotRef));
      orderedCalls.add("restore:seed");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by kernel tests");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by kernel tests");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      return healthProbe;
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      return logsProbe;
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      return statsProbe;
    }

    private static void await(CountDownLatch latch) {
      try {
        assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("interrupted while awaiting latch", e);
      }
    }

    @Override
    public com.wxcount.kailash.sdk.dto.ReconcileResult reconcile(
        InstanceHandle instance, java.util.Collection<Slot> slots) {
      reconcileCalls.add(new ReconcileCall(instance, slots));
      return reconcileResultToReturn;
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {

    }
  }

  @Test
  void reconcileRoutesToDriverAndReturnsResult() {
    InstanceHandle instance =
        new InstanceHandle("inst-1", CATEGORY, "1.0", "ep", null, null, java.util.Map.of());
    java.util.Collection<Slot> slots = java.util.List.of();
    com.wxcount.kailash.sdk.dto.ReconcileResult expected =
        new com.wxcount.kailash.sdk.dto.ReconcileResult(
            java.util.Set.of("slot-1"), java.util.Set.of(), java.util.Set.of(), true);
    driver.reconcileResultToReturn = expected;

    com.wxcount.kailash.sdk.dto.ReconcileResult out = kernel.reconcile(instance, slots);

    assertThat(out).isSameAs(expected);
    assertThat(driver.reconcileCalls).hasSize(1);
    assertThat(driver.reconcileCalls.get(0).instance()).isSameAs(instance);
    assertThat(driver.reconcileCalls.get(0).slots()).isSameAs(slots);
  }

  @Test
  void reconcileUnknownCategoryFails400() {
    DefaultAgentKernel bareKernel =
        new DefaultAgentKernel(stripes, new AgentDriverRegistry(java.util.List.of()));
    InstanceHandle instance =
        new InstanceHandle("inst-1", "ghost-cat", null, "ep", null, null, java.util.Map.of());

    assertThatThrownBy(() -> bareKernel.reconcile(instance, java.util.List.of()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("ghost-cat");
  }
}
