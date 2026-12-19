/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class KailashAgentMetricsTest {

  private static final String AGENT_A = "agent-a";
  private static final String AGENT_B = "agent-b";

  private static final List<String> AGENT_SCOPED_METER_NAMES =
      List.of(
          "kailash.agent.metrics.up",
          "kailash.agent.metrics.pull.failures",
          "kailash.agent.metrics.pull",
          "kailash.agent.metrics.withheld.families");

  private KailashMetrics newMetrics(SimpleMeterRegistry registry) {
    return new KailashMetrics(registry, mock(CategoryService.class));
  }

  @Test
  void registerCreatesUpAndWithheldGaugesAtZero() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);

    metrics.registerAgentMetrics(AGENT_A);

    Gauge up = registry.get("kailash.agent.metrics.up").tags("kailash_source", AGENT_A).gauge();
    assertThat(up.value()).isZero();
    assertThat(up.getId().getTags()).extracting(Tag::getKey).containsExactly("kailash_source");

    Gauge withheld =
        registry
            .get("kailash.agent.metrics.withheld.families")
            .tags("kailash_source", AGENT_A)
            .gauge();
    assertThat(withheld.value()).isZero();
    assertThat(withheld.getId().getTags())
        .extracting(Tag::getKey)
        .containsExactly("kailash_source");
  }

  @Test
  void upTracksLatestPullOutcome() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);
    metrics.registerAgentMetrics(AGENT_A);
    Gauge up = registry.get("kailash.agent.metrics.up").tags("kailash_source", AGENT_A).gauge();

    metrics.setAgentMetricsUp(AGENT_A, true);
    assertThat(up.value()).isEqualTo(1.0);

    metrics.setAgentMetricsUp(AGENT_A, false);
    assertThat(up.value()).isZero();
  }

  @Test
  void failuresCountPerReason() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);
    metrics.registerAgentMetrics(AGENT_A);

    metrics.incrementAgentMetricsPullFailures(AGENT_A, "timeout");
    metrics.incrementAgentMetricsPullFailures(AGENT_A, "timeout");
    metrics.incrementAgentMetricsPullFailures(AGENT_A, "disconnected");

    Counter timeout =
        registry
            .get("kailash.agent.metrics.pull.failures")
            .tags("kailash_source", AGENT_A, "reason", "timeout")
            .counter();
    Counter disconnected =
        registry
            .get("kailash.agent.metrics.pull.failures")
            .tags("kailash_source", AGENT_A, "reason", "disconnected")
            .counter();
    assertThat(timeout.count()).isEqualTo(2.0);
    assertThat(disconnected.count()).isEqualTo(1.0);
    assertThat(timeout.getId().getTags())
        .extracting(Tag::getKey)
        .containsExactlyInAnyOrder("kailash_source", "reason");
  }

  @Test
  void pullTimerCarriesTriggerTag() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);
    metrics.registerAgentMetrics(AGENT_A);

    metrics.recordAgentMetricsPull(AGENT_A, "scheduled", 25);

    Timer timer =
        registry
            .get("kailash.agent.metrics.pull")
            .tags("kailash_source", AGENT_A, "trigger", "scheduled")
            .timer();
    assertThat(timer.count()).isEqualTo(1);
    assertThat(timer.getId().getTags())
        .extracting(Tag::getKey)
        .containsExactlyInAnyOrder("kailash_source", "trigger");
  }

  @Test
  void unregisterRemovesEveryMeterOfThatAgent() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);
    metrics.registerAgentMetrics(AGENT_A);
    metrics.registerAgentMetrics(AGENT_B);
    metrics.setAgentMetricsUp(AGENT_A, true);
    metrics.setAgentMetricsUp(AGENT_B, true);
    metrics.setAgentMetricsWithheldFamilies(AGENT_A, 3);
    metrics.setAgentMetricsWithheldFamilies(AGENT_B, 4);
    metrics.incrementAgentMetricsPullFailures(AGENT_A, "timeout");
    metrics.incrementAgentMetricsPullFailures(AGENT_B, "timeout");
    metrics.recordAgentMetricsPull(AGENT_A, "scheduled", 7);
    metrics.recordAgentMetricsPull(AGENT_B, "scheduled", 7);

    metrics.unregisterAgentMetrics(AGENT_A);

    for (String name : AGENT_SCOPED_METER_NAMES) {
      assertThat(agentScopedMeter(registry, name, AGENT_A))
          .as("agent-a 注销后 %s 应已移除", name)
          .isNull();
      assertThat(agentScopedMeter(registry, name, AGENT_B))
          .as("agent-b 的 %s 不受影响", name)
          .isNotNull();
    }
    assertThat(registry.get("kailash.agent.metrics.forwarding.errors").counter().count()).isZero();
  }

  @Test
  void metricsForUnregisteredAgentAreRejected() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);

    assertThatThrownBy(() -> metrics.setAgentMetricsUp("ghost", true))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ghost");
    assertThatThrownBy(() -> metrics.setAgentMetricsWithheldFamilies("ghost", 1))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ghost");
    assertThatThrownBy(() -> metrics.incrementAgentMetricsPullFailures("ghost", "timeout"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ghost");
    assertThatThrownBy(() -> metrics.recordAgentMetricsPull("ghost", "manual", 1))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ghost");
  }

  @Test
  void forwardingErrorsCountAccumulates() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    KailashMetrics metrics = newMetrics(registry);

    metrics.incrementAgentMetricsForwardingErrors();
    metrics.incrementAgentMetricsForwardingErrors();

    assertThat(registry.get("kailash.agent.metrics.forwarding.errors").counter().count())
        .isEqualTo(2.0);
  }

  private static Meter agentScopedMeter(SimpleMeterRegistry registry, String name, String agentId) {
    return registry.find(name).tags("kailash_source", agentId).meter();
  }
}
