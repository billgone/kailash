/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentMetricsPropertiesTest {

  @Test
  void defaultsMatchTheDesign() {
    AgentMetricsProperties properties = new AgentMetricsProperties();

    assertThat(properties.getPullInterval()).isEqualTo(Duration.ofSeconds(10));
    assertThat(properties.getPullTimeout()).isEqualTo(Duration.ofSeconds(5));
    assertThat(properties.getStaleAfter()).isEqualTo(Duration.ofSeconds(30));
    assertThat(properties.getFailureLogInterval()).isEqualTo(Duration.ofMinutes(5));
    assertThat(properties.getMaxSnapshotBytes()).isEqualTo(4L * 1024 * 1024);
    assertThat(properties.getMaxSnapshotFamilies()).isEqualTo(2000);
    assertThat(properties.getMaxSnapshotPoints()).isEqualTo(50000);

    assertThatCode(properties::validate).doesNotThrowAnyException();
  }

  @Test
  void rejectsNonPositiveOrTooSmallValues() {
    AgentMetricsProperties shortInterval = new AgentMetricsProperties();
    shortInterval.setPullInterval(Duration.ofMillis(500));
    assertThatThrownBy(shortInterval::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.pull-interval");

    AgentMetricsProperties zeroTimeout = new AgentMetricsProperties();
    zeroTimeout.setPullTimeout(Duration.ZERO);
    assertThatThrownBy(zeroTimeout::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.pull-timeout");

    AgentMetricsProperties shortStale = new AgentMetricsProperties();
    shortStale.setStaleAfter(Duration.ofSeconds(9));
    assertThatThrownBy(shortStale::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.stale-after");

    AgentMetricsProperties zeroBytes = new AgentMetricsProperties();
    zeroBytes.setMaxSnapshotBytes(0);
    assertThatThrownBy(zeroBytes::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.max-snapshot-bytes");

    AgentMetricsProperties zeroFamilies = new AgentMetricsProperties();
    zeroFamilies.setMaxSnapshotFamilies(0);
    assertThatThrownBy(zeroFamilies::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.max-snapshot-families");

    AgentMetricsProperties zeroPoints = new AgentMetricsProperties();
    zeroPoints.setMaxSnapshotPoints(0);
    assertThatThrownBy(zeroPoints::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.max-snapshot-points");

    AgentMetricsProperties zeroFailureLog = new AgentMetricsProperties();
    zeroFailureLog.setFailureLogInterval(Duration.ZERO);
    assertThatThrownBy(zeroFailureLog::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent-metrics.failure-log-interval");
  }
}
