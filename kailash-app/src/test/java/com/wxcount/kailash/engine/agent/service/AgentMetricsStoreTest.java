/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentMetricsStoreTest {

  private static final String AGENT_A = "agent-a";
  private static final String AGENT_B = "agent-b";
  private static final String AGENT_C = "agent-c";

  private final long[] now = {0};

  private AgentMetricsStore newStore() {
    LongSupplier nanoClock = () -> now[0];
    return new AgentMetricsStore(nanoClock);
  }

  private static List<MetricSnapshot> oneFamily() {
    GaugeSnapshot snapshot =
        new GaugeSnapshot(
            new MetricMetadata("it_store_gauge", "it store gauge", null),
            List.of(
                new GaugeSnapshot.GaugeDataPointSnapshot(
                    1.0, Labels.of("kailash_source", AGENT_A), null)));
    return List.of(snapshot);
  }

  @Test
  void registerReturnsTrueOnlyForNewRecord() {
    AgentMetricsStore store = newStore();

    assertThat(store.register(AGENT_A)).isTrue();
    assertThat(store.register(AGENT_A)).isFalse();
  }

  @Test
  void markDisconnectedDropsForwardedButKeepsRecord() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    store.recordSuccess(AGENT_A, oneFamily());

    store.markDisconnected(AGENT_A);

    assertThat(store.isConnected(AGENT_A)).isFalse();
    assertThat(store.forwarded(AGENT_A)).isEmpty();
    assertThat(store.exists(AGENT_A)).as("断连只翻标记，记录应还在").isTrue();
    assertThat(store.register(AGENT_A)).as("记录还在时 register 不是新建").isFalse();
  }

  @Test
  void connectedAgentIdsAreSortedAndOnlyConnected() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_C);
    store.register(AGENT_A);
    store.register(AGENT_B);
    store.markDisconnected(AGENT_B);

    assertThat(store.connectedAgentIds()).containsExactly(AGENT_A, AGENT_C);
  }

  @Test
  void tryLockIsExclusiveUntilClosed() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);

    AgentMetricsStore.PullLock first = store.tryLock(AGENT_A);
    assertThat(first).isNotNull();
    assertThat(store.tryLock(AGENT_A)).as("已有拉取在进行时第二次拿锁应为 null").isNull();

    first.close();
    assertThat(store.tryLock(AGENT_A)).as("close 释放锁后应能重新拿到").isNotNull();
  }

  @Test
  void pullLockCloseIsIdempotentAndDoesNotDoubleRelease() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    AgentMetricsStore.PullLock lock = store.tryLock(AGENT_A);
    assertThat(lock).isNotNull();

    lock.close();
    lock.close();

    AgentMetricsStore.PullLock reacquired = store.tryLock(AGENT_A);
    assertThat(reacquired).as("第一次 close 应恰好归还一次许可——锁可再取").isNotNull();
    assertThat(store.tryLock(AGENT_A)).as("许可不得被重复归还抬到 2——此刻再取应判忙返回 null").isNull();
    reacquired.close();
  }

  @Test
  void recordSuccessOnDisconnectedRecordIsIgnored() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    store.recordFailure(AGENT_A, "timeout");
    store.markDisconnected(AGENT_A);

    boolean recorded = store.recordSuccess(AGENT_A, oneFamily());

    assertThat(recorded).as("断连后的成功应被拒收（返回 false）").isFalse();
    assertThat(store.forwarded(AGENT_A)).as("断连后的成功不入仓").isEmpty();
    assertThat(store.consecutiveFailures(AGENT_A)).as("断连后连败不清零").isEqualTo(1);
    assertThat(store.exposedAgents(Duration.ofSeconds(30)))
        .as("最近成功时刻不动——断连 agent 不回到暴露清单")
        .isEmpty();
  }

  @Test
  void exposedAgentsIncludeRecentSuccessOnly() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    Duration staleAfter = Duration.ofSeconds(30);

    store.recordSuccess(AGENT_A, oneFamily());
    assertThat(store.exposedAgents(staleAfter))
        .extracting(AgentMetricsStore.ExposedAgent::agentId)
        .containsExactly(AGENT_A);
    assertThat(store.exposedAgents(staleAfter).get(0).families())
        .as("暴露清单应携带该 agent 当前持有的转发族")
        .hasSize(1);

    now[0] += Duration.ofSeconds(31).toNanos();
    assertThat(store.exposedAgents(staleAfter)).isEmpty();
  }

  @Test
  void agentWithoutSuccessIsNotExposed() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);

    assertThat(store.exposedAgents(Duration.ofSeconds(30))).isEmpty();
  }

  @Test
  void consecutiveFailuresGrowOnFailureAndResetOnSuccess() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);

    store.recordFailure(AGENT_A, "agent_error");
    store.recordFailure(AGENT_A, "agent_error");
    assertThat(store.consecutiveFailures(AGENT_A)).isEqualTo(2);

    assertThat(store.recordSuccess(AGENT_A, oneFamily())).as("在线记录的入账应返回 true").isTrue();
    assertThat(store.consecutiveFailures(AGENT_A)).isZero();
  }

  @Test
  void successClearsTheFailureLogRateLimitTimestamps() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    Duration minInterval = Duration.ofMinutes(5);

    store.recordFailure(AGENT_A, "timeout");
    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval)).isTrue();
    store.markFailureLogged(AGENT_A, "timeout");
    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval)).as("限频间隔内不应再打").isFalse();

    store.recordSuccess(AGENT_A, oneFamily());
    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval))
        .as("恢复后限频时刻清零——新一轮失败应立刻允许再打")
        .isTrue();
  }

  @Test
  void shouldLogFailureIsRateLimitedPerInterval() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    Duration minInterval = Duration.ofMinutes(5);

    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval)).isTrue();
    store.markFailureLogged(AGENT_A, "timeout");

    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval))
        .as("限频间隔内同一原因不应再打日志")
        .isFalse();

    now[0] += minInterval.toNanos() + 1;
    assertThat(store.shouldLogFailure(AGENT_A, "timeout", minInterval)).as("过了限频间隔后应允许再打").isTrue();
  }

  @Test
  void forgetRemovesAllState() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    store.recordSuccess(AGENT_A, oneFamily());
    store.recordFailure(AGENT_A, "timeout");

    assertThat(store.forget(AGENT_A)).isTrue();

    assertThat(store.forwarded(AGENT_A)).isEmpty();
    assertThat(store.connectedAgentIds()).doesNotContain(AGENT_A);
    assertThat(store.consecutiveFailures(AGENT_A)).isZero();
    assertThat(store.exists(AGENT_A)).isFalse();
    assertThat(store.forget(AGENT_A)).as("重复 forget 应返回 false").isFalse();
  }

  @Test
  void recordSuccessReplacesTheWholeForwardedList() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    store.recordSuccess(AGENT_A, oneFamily());

    List<MetricSnapshot> second = oneFamily();
    store.recordSuccess(AGENT_A, second);

    assertThat(store.forwarded(AGENT_A)).isSameAs(second);
  }

  @Test
  void unknownAgentIdIsSilentlyIgnoredByEveryEntry() throws Exception {
    AgentMetricsStore store = newStore();

    store.markDisconnected("ghost");
    assertThat(store.tryLock("ghost")).as("tryLock 无记录返回 null").isNull();
    assertThat(store.lock("ghost", Duration.ofMillis(1))).as("lock 无记录返回 null").isNull();
    assertThat(store.recordSuccess("ghost", oneFamily())).as("无记录的入账应被拒收（返回 false）").isFalse();
    store.recordFailure("ghost", "timeout");
    assertThat(store.shouldLogFailure("ghost", "timeout", Duration.ofMinutes(5)))
        .as("shouldLogFailure 无记录返回 false")
        .isFalse();
    store.markFailureLogged("ghost", "timeout");

    assertThat(store.exists("ghost")).as("以上调用不得创建记录").isFalse();
    assertThat(store.isConnected("ghost")).isFalse();
    assertThat(store.forwarded("ghost")).isEmpty();
    assertThat(store.consecutiveFailures("ghost")).isZero();
  }

  @Test
  void isConnectedIsFalseForRegisteredButDisconnectedAgent() {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    store.markDisconnected(AGENT_A);

    assertThat(store.isConnected(AGENT_A)).as("记录存在但断连时 isConnected 应为 false").isFalse();
  }

  @Test
  void lockReturnsNullWhenThePullLockIsAlreadyHeld() throws Exception {
    AgentMetricsStore store = newStore();
    store.register(AGENT_A);
    AgentMetricsStore.PullLock held = store.tryLock(AGENT_A);
    assertThat(held).isNotNull();

    assertThat(store.lock(AGENT_A, Duration.ofMillis(1))).as("锁被占时 lock 等不到应返回 null").isNull();

    held.close();
    assertThat(store.lock(AGENT_A, Duration.ofMillis(1))).isNotNull();
  }
}
