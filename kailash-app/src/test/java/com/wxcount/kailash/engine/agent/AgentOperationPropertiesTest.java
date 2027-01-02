/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentOperationPropertiesTest {

  @Test
  void validateRejectsPoolRecycleInAgentOperationMap() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.getOperationTimeouts().put("pool-recycle", Duration.ofSeconds(900));

    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("unknown operation: pool-recycle");
  }

  @Test
  void resolveUsesBuiltInDefaultsPerOperation() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(60));
    assertThat(properties.resolveOperationTimeout(OperationType.DEPROVISION, false))
        .isEqualTo(Duration.ofSeconds(60));
    assertThat(properties.resolveOperationTimeout(OperationType.PROVISION, false))
        .isEqualTo(Duration.ofSeconds(600));
    assertThat(properties.resolveOperationTimeout(OperationType.SNAPSHOT, false))
        .isEqualTo(Duration.ofSeconds(1800));
    assertThat(properties.resolveOperationTimeout(OperationType.RESTORE, false))
        .isEqualTo(Duration.ofSeconds(1800));
  }

  @Test
  void resolvePrefersPerOperationOverGlobal() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(90));
    properties.getOperationTimeouts().put("provision", Duration.ofSeconds(120));

    assertThat(properties.resolveOperationTimeout(OperationType.PROVISION, false))
        .isEqualTo(Duration.ofSeconds(120));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(90));
    assertThat(properties.resolveOperationTimeout(OperationType.SNAPSHOT, false))
        .isEqualTo(Duration.ofSeconds(90));
  }

  @Test
  void resolveFallsBackToGlobalWhenNoPerOperationValue() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(45));

    for (OperationType operationType : OperationType.values()) {
      assertThat(properties.resolveOperationTimeout(operationType, false))
          .isEqualTo(Duration.ofSeconds(45));
    }
  }

  @Test
  void resolveAcquireWithSnapshotRefUsesRestoreTier() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, true))
        .isEqualTo(Duration.ofSeconds(1800));

    properties.getOperationTimeouts().put("restore", Duration.ofSeconds(30));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, true))
        .isEqualTo(Duration.ofSeconds(30));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(60));
  }

  @Test
  void probeOperationsUseTenSecondTier() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_HEALTH, false))
        .isEqualTo(Duration.ofSeconds(10));
    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_LOGS, false))
        .isEqualTo(Duration.ofSeconds(10));
    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_STATS, false))
        .isEqualTo(Duration.ofSeconds(10));

    properties.setProbeTimeout(Duration.ofSeconds(3));
    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_HEALTH, false))
        .isEqualTo(Duration.ofSeconds(3));

    properties.getOperationTimeouts().put("probe_health", Duration.ofSeconds(2));
    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_HEALTH, false))
        .isEqualTo(Duration.ofSeconds(2));
    assertThat(properties.resolveOperationTimeout(OperationType.PROBE_LOGS, false))
        .isEqualTo(Duration.ofSeconds(3));
  }

  @Test
  void reconcileTimeoutDefaultsToThirtySecondsAndIsOverridable() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.getReconcileTimeout()).isEqualTo(Duration.ofSeconds(30));

    properties.setReconcileTimeout(Duration.ofSeconds(5));
    assertThat(properties.getReconcileTimeout()).isEqualTo(Duration.ofSeconds(5));
  }

  @Test
  void pingSilenceDefaultsToThirtySecondsAndIsOverridable() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.getPingSilence()).isEqualTo(Duration.ofSeconds(30));

    properties.setPingSilence(Duration.ofSeconds(120));
    assertThat(properties.getPingSilence()).isEqualTo(Duration.ofSeconds(120));
  }

  @Test
  void heartbeatIntervalDefaultsToTenSeconds() {
    assertThat(new AgentOperationProperties().getHeartbeatInterval())
        .isEqualTo(Duration.ofSeconds(10));
  }

  @ParameterizedTest
  @ValueSource(longs = {500L, 1_500L, 61_000L})
  void heartbeatIntervalRejectsOutOfRange(long milliseconds) {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatInterval(Duration.ofMillis(milliseconds));

    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.heartbeat-interval")
        .hasMessageContaining("set it to a whole number of seconds from 1s to 60s")
        .hasMessageContaining(Duration.ofMillis(milliseconds).toString());
  }

  @ParameterizedTest
  @ValueSource(longs = {0L, -1_000L})
  void heartbeatIntervalRejectsNonPositive(long milliseconds) {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatInterval(Duration.ofMillis(milliseconds));

    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.heartbeat-interval")
        .hasMessageContaining(Duration.ofMillis(milliseconds).toString());
  }

  @ParameterizedTest
  @ValueSource(longs = {1L, 1_000L, 500_000L, 999_000L})
  void heartbeatIntervalRejectsSubMillisecondFractions(long nanos) {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatInterval(Duration.ofNanos(nanos));

    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.heartbeat-interval")
        .hasMessageContaining(Duration.ofNanos(nanos).toString());
  }

  @ParameterizedTest
  @ValueSource(longs = {1_000L, 10_000L, 60_000L})
  void heartbeatIntervalAcceptsWholeSecondsInRange(long milliseconds) {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatInterval(Duration.ofMillis(milliseconds));

    assertThatCode(properties::validate).doesNotThrowAnyException();

    assertThat(properties.getHeartbeatInterval().toSeconds()).isBetween(1L, 60L);
  }

  @Test
  void validateRejectsBadConfiguration() {
    AgentOperationProperties unknown = new AgentOperationProperties();
    unknown.getOperationTimeouts().put("warp", Duration.ofSeconds(60));
    assertThatThrownBy(unknown::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("unknown operation: warp");

    AgentOperationProperties upper = new AgentOperationProperties();
    upper.getOperationTimeouts().put("PROVISION", Duration.ofSeconds(60));
    assertThatThrownBy(upper::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must be lowercase");

    AgentOperationProperties zeroReconcile = new AgentOperationProperties();
    zeroReconcile.setReconcileTimeout(Duration.ZERO);
    assertThatThrownBy(zeroReconcile::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.reconcile-timeout");

    AgentOperationProperties zeroGlobal = new AgentOperationProperties();
    zeroGlobal.setOperationTimeout(Duration.ZERO);
    assertThatThrownBy(zeroGlobal::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.operation-timeout");

    AgentOperationProperties zeroPingSilence = new AgentOperationProperties();
    zeroPingSilence.setPingSilence(Duration.ZERO);
    assertThatThrownBy(zeroPingSilence::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.ping-silence");

    AgentOperationProperties zeroProbe = new AgentOperationProperties();
    zeroProbe.setProbeTimeout(Duration.ZERO);
    assertThatThrownBy(zeroProbe::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.probe-timeout");

    AgentOperationProperties zeroStrikes = new AgentOperationProperties();
    zeroStrikes.setHeartbeatUnhealthyStrikes(0);
    assertThatThrownBy(zeroStrikes::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.heartbeat-unhealthy-strikes");

    AgentOperationProperties negativeStrikes = new AgentOperationProperties();
    negativeStrikes.setHeartbeatUnhealthyStrikes(-2);
    assertThatThrownBy(negativeStrikes::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.heartbeat-unhealthy-strikes");

    AgentOperationProperties valid = new AgentOperationProperties();
    valid.setOperationTimeout(Duration.ofSeconds(90));
    valid.getOperationTimeouts().put("provision", Duration.ofSeconds(120));
    valid.setReconcileTimeout(Duration.ofSeconds(30));
    valid.setPingSilence(Duration.ofSeconds(45));
    valid.setHeartbeatUnhealthyStrikes(1);
    assertThatCode(valid::validate).doesNotThrowAnyException();
  }

  @Test
  void accessorsRoundTrip() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setProbeTimeout(Duration.ofSeconds(11));
    assertThat(properties.getProbeTimeout()).isEqualTo(Duration.ofSeconds(11));
    properties.setOperationTimeout(Duration.ofSeconds(77));
    assertThat(properties.getOperationTimeout()).isEqualTo(Duration.ofSeconds(77));
    properties.setOperationTimeouts(java.util.Map.of("provision", Duration.ofSeconds(120)));
    assertThat(properties.getOperationTimeouts())
        .containsEntry("provision", Duration.ofSeconds(120));
    properties.setDownAlertThreshold(Duration.ofMinutes(9));
    assertThat(properties.getDownAlertThreshold()).isEqualTo(Duration.ofMinutes(9));
    properties.setHeartbeatUnhealthyStrikes(5);
    assertThat(properties.getHeartbeatUnhealthyStrikes()).isEqualTo(5);
  }
}
