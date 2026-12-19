/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentMetricsSnapshotDecoderTest {

  private static final String AGENT_A = "agent-a";

  private static Map<String, Object> validGaugeResult() {
    return Map.of(
        "schemaVersion",
        1,
        "families",
        List.of(
            Map.of(
                "name",
                "agent_cpu_usage",
                "type",
                "gauge",
                "help",
                "cpu usage",
                "points",
                List.of(Map.of("labels", Map.of("env", "it"), "value", 0.5)))));
  }

  private static Map<String, Object> negativeCounterResult() {
    return Map.of(
        "schemaVersion",
        1,
        "families",
        List.of(
            Map.of(
                "name",
                "agent_events",
                "type",
                "counter",
                "points",
                List.of(Map.of("labels", Map.of(), "value", -1.0)))));
  }

  @Test
  void decodesValidResultAndAddsSourceLabel() {
    AgentMetricsSnapshotDecoder decoder = newDecoder(new AgentMetricsProperties());

    AgentMetricsSnapshotDecoder.DecodedSnapshot decoded =
        decoder.decode(validGaugeResult(), AGENT_A);

    assertThat(decoded.wireFamilyCount()).isEqualTo(1);
    assertThat(decoded.families()).hasSize(1);
    MetricSnapshot family = decoded.families().get(0);
    assertThat(family).isInstanceOf(GaugeSnapshot.class);
    GaugeSnapshot.GaugeDataPointSnapshot point = ((GaugeSnapshot) family).getDataPoints().get(0);
    assertThat(point.getLabels().get("kailash_source")).isEqualTo(AGENT_A);
    assertThat(point.getLabels().get("env")).isEqualTo("it");
  }

  @Test
  void nullResultIsInvalid() {
    AgentMetricsSnapshotDecoder decoder = newDecoder(new AgentMetricsProperties());

    assertThatThrownBy(() -> decoder.decode(null, AGENT_A)).isInstanceOf(BadRequestException.class);
  }

  @Test
  void resultOverByteLimitIsInvalid() {
    AgentMetricsProperties properties = new AgentMetricsProperties();
    properties.setMaxSnapshotBytes(10);
    AgentMetricsSnapshotDecoder decoder = newDecoder(properties);

    assertThatThrownBy(() -> decoder.decode(validGaugeResult(), AGENT_A))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void versionMismatchIsInvalid() {
    AgentMetricsSnapshotDecoder decoder = newDecoder(new AgentMetricsProperties());
    Map<String, Object> futureVersion = Map.of("schemaVersion", 2, "families", List.of());

    assertThatThrownBy(() -> decoder.decode(futureVersion, AGENT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("schemaVersion");
  }

  @Test
  void anyClientModelRejectionIsInvalid() {
    AgentMetricsSnapshotDecoder decoder = newDecoder(new AgentMetricsProperties());

    assertThatThrownBy(() -> decoder.decode(negativeCounterResult(), AGENT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(AGENT_A);
  }

  private static AgentMetricsSnapshotDecoder newDecoder(AgentMetricsProperties properties) {
    return new AgentMetricsSnapshotDecoder(JsonMapper.builder().build(), properties);
  }
}
