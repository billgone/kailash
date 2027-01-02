/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentStripeExecutorTest {

  private AgentStripeExecutor executor;

  @AfterEach
  void tearDown() {
    executor = null;
  }

  @Test
  void sameSlotAlwaysMapsToSameStripeLock() {
    executor = new AgentStripeExecutor();

    for (String slotId : List.of("slot-1", "slot-dp", "slot-busy", "kg-AbCd1234")) {
      ReentrantLock first = executor.lockFor(slotId);
      assertThat(first).as("条带锁预分配，slotId=%s 首次取用即非 null", slotId).isNotNull();
      for (int i = 0; i < 10; i++) {
        assertThat(executor.lockFor(slotId))
            .as("slotId=%s 第 %d 次取用与首次恒同锁对象（无懒建/无清理——确定性取用）", slotId, i + 2)
            .isSameAs(first);
      }
    }
  }

  @Test
  void stripeIndexIsStableAndBounded() {
    for (int i = 0; i < 1000; i++) {
      String slotId = "slot-" + i;
      int index = AgentStripeExecutor.stripeIndexOf(slotId);
      assertThat(index)
          .as("slotId=%s 的条带下标须落在 [0, %d)", slotId, AgentStripeExecutor.STRIPE_COUNT)
          .isBetween(0, AgentStripeExecutor.STRIPE_COUNT - 1);
      assertThat(AgentStripeExecutor.stripeIndexOf(slotId))
          .as("同 slotId 恒同下标（确定性映射）")
          .isEqualTo(index);
    }
  }

  @Test
  void sameSlotSerializes() throws Exception {
    executor = new AgentStripeExecutor();

    CountDownLatch firstStarted = new CountDownLatch(1);
    CountDownLatch firstRelease = new CountDownLatch(1);
    List<String> timeline = Collections.synchronizedList(new ArrayList<>());
    Thread first =
        threadOf(
            () ->
                executor.execute(
                    "slot-1",
                    () -> {
                      timeline.add("first:start");
                      firstStarted.countDown();
                      await(firstRelease);
                      timeline.add("first:end");
                      return null;
                    }));
    first.start();
    assertThat(firstStarted.await(5, TimeUnit.SECONDS)).isTrue();

    Thread second =
        threadOf(
            () ->
                executor.execute(
                    "slot-1",
                    () -> {
                      timeline.add("second:start");
                      return null;
                    }));
    second.start();
    Thread.sleep(150);
    assertThat(timeline).containsExactly("first:start");
    assertThat(executor.inflight()).as("等锁中的第二条不计在飞（持锁才计数）").isEqualTo(1);

    firstRelease.countDown();
    first.join(5_000);
    second.join(5_000);
    assertThat(timeline)
        .as("第一条结束后第二条才进入，且先后有序")
        .containsExactly("first:start", "first:end", "second:start");
  }

  @Test
  void differentSlotsParallel() throws Exception {
    executor = new AgentStripeExecutor();

    String slotA = null;
    String slotB = null;
    for (int i = 0; i < 100 && slotB == null; i++) {
      String candidate = "parallel-slot-" + i;
      if (slotA == null) {
        slotA = candidate;
      } else if (AgentStripeExecutor.stripeIndexOf(candidate)
          != AgentStripeExecutor.stripeIndexOf(slotA)) {
        slotB = candidate;
      }
    }
    assertThat(slotB).as("候选池内必存在一对不同条带的 slotId").isNotNull();
    final String slotIdA = slotA;
    final String slotIdB = slotB;

    CountDownLatch bothRunning = new CountDownLatch(2);
    CountDownLatch release = new CountDownLatch(1);
    Thread a =
        threadOf(
            () ->
                executor.execute(
                    slotIdA,
                    () -> {
                      bothRunning.countDown();
                      await(release);
                      return null;
                    }));
    Thread b =
        threadOf(
            () ->
                executor.execute(
                    slotIdB,
                    () -> {
                      bothRunning.countDown();
                      await(release);
                      return null;
                    }));
    a.start();
    b.start();

    assertThat(bothRunning.await(5, TimeUnit.SECONDS)).as("两个 slot 的任务应同时在飞（各自条带锁独立）");
    assertThat(executor.inflight()).as("两把条带锁同时被持有").isEqualTo(2);
    release.countDown();
    a.join(5_000);
    b.join(5_000);
  }

  @Test
  void tryLockTimeoutFailsFast() throws Exception {
    executor = new AgentStripeExecutor();

    CountDownLatch holdStarted = new CountDownLatch(1);
    CountDownLatch holdRelease = new CountDownLatch(1);
    Thread holder =
        threadOf(
            () ->
                executor.execute(
                    "slot-busy",
                    () -> {
                      holdStarted.countDown();

                      try {
                        assertThat(holdRelease.await(30, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                      }
                      return null;
                    }));
    holder.start();
    assertThat(holdStarted.await(5, TimeUnit.SECONDS)).isTrue();

    List<Throwable> caught = Collections.synchronizedList(new ArrayList<>());
    List<String> failedLockKeys = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch failureObserved = new CountDownLatch(1);
    executor.onLockFailure(
        key -> {
          failedLockKeys.add(key);
          failureObserved.countDown();
        });
    CountDownLatch waiterDone = new CountDownLatch(1);
    Thread waiter =
        threadOf(
            () -> {
              try {
                executor.execute("slot-busy", () -> null);
              } catch (RuntimeException e) {
                caught.add(e);
              } finally {
                waiterDone.countDown();
              }
            });
    waiter.start();
    assertThat(waiterDone.await(AgentStripeExecutor.LOCK_WAIT_SECONDS + 15, TimeUnit.SECONDS))
        .as("等锁须在 LOCK_WAIT_SECONDS 上界 + 余量内快速失败（不无限排队）")
        .isTrue();
    assertThat(caught).as("失败形态 = BadRequestException（slot busy on agent）").hasSize(1);
    assertThat(caught.get(0))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("slot busy on agent");
    assertThat(failureObserved.await(1, TimeUnit.SECONDS)).as("实际 tryLock 失败后必须触发观察钩子").isTrue();
    assertThat(failedLockKeys).containsExactly("slot-busy");

    holdRelease.countDown();
    holder.join(5_000);
  }

  @Test
  void execute_interruptedWhileWaitingForSlotLock_throwsInternalAndRestoresInterruptFlag()
      throws Exception {
    executor = new AgentStripeExecutor();

    String slotId = "slot-interrupt";
    ReentrantLock stripe = executor.lockFor(slotId);
    stripe.lock();
    AtomicReference<Exception> thrown = new AtomicReference<>();
    AtomicBoolean interruptFlagRestored = new AtomicBoolean(false);
    Thread worker =
        threadOf(
            () -> {
              try {
                executor.execute(slotId, () -> null);
              } catch (Exception e) {
                thrown.set(e);

                interruptFlagRestored.set(Thread.currentThread().isInterrupted());
              }
            });
    worker.start();

    worker.interrupt();
    worker.join(5_000);
    stripe.unlock();

    assertThat(thrown.get())
        .as("中断路径 = InternalErrorException（非 slot busy 的 BadRequestException）")
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("interrupted while waiting for the slot lock")
        .hasMessageContaining(slotId)
        .hasCauseInstanceOf(InterruptedException.class);
    assertThat(interruptFlagRestored.get()).as("中断标记须在 catch 内恢复").isTrue();
    assertThat(executor.inflight()).as("中断发生在等锁期——未持锁，在飞计数不动").isZero();
  }

  @Test
  void inflightCountTracksLockHolding() throws Exception {
    executor = new AgentStripeExecutor();

    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder =
        threadOf(
            () ->
                executor.execute(
                    "slot-c",
                    () -> {
                      started.countDown();
                      await(release);
                      return null;
                    }));
    holder.start();
    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(executor.inflight()).isEqualTo(1);

    release.countDown();
    awaitZeroInflight(executor);
    assertThat(executor.inflight()).isZero();
  }

  @Test
  void lockFailureListenerExceptionIsSwallowed() throws Exception {
    executor = new AgentStripeExecutor();
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicBoolean listenerCalled = new AtomicBoolean();
    executor.onLockFailure(
        key -> {
          listenerCalled.set(true);
          throw new IllegalStateException("listener boom");
        });
    Thread holder =
        threadOf(
            () ->
                executor.execute(
                    "slot-busy",
                    () -> {
                      started.countDown();
                      try {
                        assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                      }
                      return null;
                    }));
    holder.start();
    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
    try {
      org.assertj.core.api.Assertions.assertThatThrownBy(
              () -> executor.execute("slot-busy", () -> "unreachable"))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("slot busy on agent");
      assertThat(listenerCalled).isTrue();
    } finally {
      release.countDown();
      holder.join(5_000);
    }
  }

  @Test
  void idleListenerFiresWhenHoldingDrainsToZero() throws Exception {
    executor = new AgentStripeExecutor();
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger idleCount = new AtomicInteger();
    executor.onIdle(idleCount::incrementAndGet);
    Thread holder =
        threadOf(
            () ->
                executor.execute(
                    "slot-idle",
                    () -> {
                      started.countDown();
                      await(release);
                      return null;
                    }));
    holder.start();
    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(idleCount.get()).as("持锁期间不触发").isZero();

    release.countDown();
    long deadline = System.currentTimeMillis() + 5_000;
    while (idleCount.get() == 0 && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(idleCount.get()).as("归零时刻恰好触发一次").isEqualTo(1);
    holder.join(5_000);
  }

  @Test
  void idleListenerExceptionSwallowed() {
    executor = new AgentStripeExecutor();
    executor.onIdle(
        () -> {
          throw new IllegalStateException("listener boom");
        });
    AtomicInteger ran = new AtomicInteger();
    executor.execute("slot-a", () -> ran.incrementAndGet());
    executor.execute("slot-b", () -> ran.incrementAndGet());
    assertThat(ran.get()).as("回调异常不影响调用方线程收尾与后续任务").isEqualTo(2);
  }

  @Test
  void nestedExecuteOnSameSlotReenters() {
    executor = new AgentStripeExecutor();
    List<String> order = Collections.synchronizedList(new ArrayList<>());

    executor.execute(
        "slot-re",
        () -> {
          order.add("outer:start");
          executor.execute("slot-re", () -> order.add("inner"));
          order.add("outer:end");
          return null;
        });

    assertThat(order).containsExactly("outer:start", "inner", "outer:end");
    assertThat(executor.inflight()).as("嵌套结束后归零").isZero();
  }

  @Test
  void lockLifecycleLogsCarryCorrelationIds() {
    executor = new AgentStripeExecutor();
    ch.qos.logback.classic.Logger logger =
        (ch.qos.logback.classic.Logger)
            org.slf4j.LoggerFactory.getLogger(AgentStripeExecutor.class);
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
        new ch.qos.logback.core.read.ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      executor.execute("slot-log", "req-log", "op-log", "agent-log", () -> "done");
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }

    assertThat(appender.list)
        .extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
        .filteredOn(message -> message.contains("key=slot-log"))
        .hasSize(4)
        .allSatisfy(
            message ->
                assertThat(message)
                    .contains("requestId=req-log", "operationId=op-log", "agentId=agent-log"));
  }

  private static Thread threadOf(Runnable body) {
    Thread t = new Thread(body, "stripe-executor-test");
    t.setDaemon(true);
    return t;
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(5, TimeUnit.SECONDS)).as("latch released within 5s").isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while awaiting latch", e);
    }
  }

  private static void awaitZeroInflight(AgentStripeExecutor executor) throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (executor.inflight() > 0 && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
  }
}
