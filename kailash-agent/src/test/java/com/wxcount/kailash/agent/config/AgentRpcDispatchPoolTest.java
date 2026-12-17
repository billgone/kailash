/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRpcDispatchPoolTest {

  private ExecutorService pool;

  @AfterEach
  void tearDown() {
    if (pool != null) {
      pool.shutdownNow();
      pool = null;
    }
  }

  @Test
  void poolCapsConcurrentThreadsAtConfiguredMax() throws Exception {
    AgentBeanConfiguration configuration = new AgentBeanConfiguration();
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.setMaxConcurrentOps(3);
    pool = configuration.agentRpcDispatchExecutor(properties);

    AtomicInteger running = new AtomicInteger();
    AtomicInteger maxObserved = new AtomicInteger();
    int tasks = 30;
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch allDone = new CountDownLatch(tasks);

    for (int i = 0; i < tasks; i++) {
      pool.execute(
          () -> {
            try {
              int now = running.incrementAndGet();
              maxObserved.accumulateAndGet(now, Math::max);

              release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            } finally {
              running.decrementAndGet();
              allDone.countDown();
            }
          });
    }

    Thread.sleep(500);

    assertThat(maxObserved.get())
        .as(
            "同时执行线程数峰值 = agent.max-concurrent-ops=3（结构性上限，超出者在池队列排队；"
                + "cached 池下 30 任务各开新线程峰值 = 30，此断言红）")
        .isEqualTo(3);

    release.countDown();
    assertThat(allDone.await(10, TimeUnit.SECONDS)).as("释放后全部任务收尾").isTrue();
  }

  @Test
  void dispatchThreadsAreNamedWithIndex() throws Exception {
    AgentBeanConfiguration configuration = new AgentBeanConfiguration();
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.setMaxConcurrentOps(2);
    pool = configuration.agentRpcDispatchExecutor(properties);

    List<String> threadNames = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch twoSeen = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);

    for (int i = 0; i < 2; i++) {
      pool.execute(
          () -> {
            try {
              threadNames.add(Thread.currentThread().getName());
              if (threadNames.size() == 2) {
                twoSeen.countDown();
              }
              release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          });
    }
    assertThat(twoSeen.await(5, TimeUnit.SECONDS)).as("两线程应同时启动").isTrue();
    release.countDown();

    assertThat(threadNames)
        .as("线程名 = agent-rpc-dispatch-N 编号区分")
        .containsExactlyInAnyOrder("agent-rpc-dispatch-1", "agent-rpc-dispatch-2");
  }
}
