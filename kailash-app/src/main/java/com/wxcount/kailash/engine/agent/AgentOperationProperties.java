/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.agent")
public class AgentOperationProperties {

  private Duration operationTimeout;

  private Map<String, Duration> operationTimeouts = new ConcurrentHashMap<>();

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration downAlertThreshold = Duration.ofMinutes(15);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration healthScanInterval = Duration.ofSeconds(10);

  @DurationUnit(ChronoUnit.HOURS)
  private Duration operationRetention = Duration.ofHours(24);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration operationRetentionScanInterval = Duration.ofSeconds(60);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration reconcileTimeout = Duration.ofSeconds(30);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration heartbeatInterval = Duration.ofSeconds(10);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration pingSilence = Duration.ofSeconds(30);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration probeTimeout = Duration.ofSeconds(10);

  private int heartbeatUnhealthyStrikes = 3;

  public Duration getReconcileTimeout() {
    return reconcileTimeout;
  }

  public void setReconcileTimeout(Duration reconcileTimeout) {
    this.reconcileTimeout = reconcileTimeout;
  }

  public Duration getHeartbeatInterval() {
    return heartbeatInterval;
  }

  public void setHeartbeatInterval(Duration heartbeatInterval) {
    this.heartbeatInterval = heartbeatInterval;
  }

  public Duration getPingSilence() {
    return pingSilence;
  }

  public void setPingSilence(Duration pingSilence) {
    this.pingSilence = pingSilence;
  }

  public Duration getProbeTimeout() {
    return probeTimeout;
  }

  public void setProbeTimeout(Duration probeTimeout) {
    this.probeTimeout = probeTimeout;
  }

  public int getHeartbeatUnhealthyStrikes() {
    return heartbeatUnhealthyStrikes;
  }

  public void setHeartbeatUnhealthyStrikes(int heartbeatUnhealthyStrikes) {
    this.heartbeatUnhealthyStrikes = heartbeatUnhealthyStrikes;
  }

  public Duration getOperationTimeout() {
    return operationTimeout;
  }

  public void setOperationTimeout(Duration operationTimeout) {
    this.operationTimeout = operationTimeout;
  }

  public Map<String, Duration> getOperationTimeouts() {
    return operationTimeouts;
  }

  public void setOperationTimeouts(Map<String, Duration> operationTimeouts) {
    this.operationTimeouts = new ConcurrentHashMap<>(operationTimeouts);
  }

  public Duration getDownAlertThreshold() {
    return downAlertThreshold;
  }

  public void setDownAlertThreshold(Duration downAlertThreshold) {
    this.downAlertThreshold = downAlertThreshold;
  }

  public Duration getHealthScanInterval() {
    return healthScanInterval;
  }

  public void setHealthScanInterval(Duration healthScanInterval) {
    this.healthScanInterval = healthScanInterval;
  }

  public Duration getOperationRetention() {
    return operationRetention;
  }

  public void setOperationRetention(Duration operationRetention) {
    this.operationRetention = operationRetention;
  }

  public Duration getOperationRetentionScanInterval() {
    return operationRetentionScanInterval;
  }

  public void setOperationRetentionScanInterval(Duration operationRetentionScanInterval) {
    this.operationRetentionScanInterval = operationRetentionScanInterval;
  }

  public Duration resolveOperationTimeout(
      OperationType operationType, boolean acquireWithSnapshot) {
    OperationType effectiveType =
        operationType == OperationType.ACQUIRE && acquireWithSnapshot
            ? OperationType.RESTORE
            : operationType;
    Duration perOperation = operationTimeouts.get(configurationKey(effectiveType));
    if (perOperation != null) {
      return perOperation;
    }
    if (operationTimeout != null) {
      return operationTimeout;
    }
    return switch (effectiveType) {
      case ACQUIRE, DEPROVISION, RECONCILE -> Duration.ofSeconds(60);
      case PROVISION -> Duration.ofSeconds(600);
      case SNAPSHOT, RESTORE -> Duration.ofSeconds(1800);
      case PROBE_HEALTH, PROBE_LOGS, PROBE_STATS -> probeTimeout;
    };
  }

  @PostConstruct
  public void validate() {
    if (operationTimeout != null) {
      requirePositive("kailash.agent.operation-timeout", operationTimeout);
    }
    operationTimeouts.forEach(
        (operation, timeout) -> {

          try {
            OperationType.valueOf(operation.toUpperCase(Locale.ROOT));
          } catch (IllegalArgumentException exception) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "kailash.agent.operation-timeouts has unknown operation: " + operation,
                exception);
          }
          if (!configurationKey(OperationType.valueOf(operation.toUpperCase(Locale.ROOT)))
              .equals(operation)) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "kailash.agent.operation-timeouts keys must be lowercase: " + operation);
          }
          requirePositive("kailash.agent.operation-timeouts." + operation, timeout);
        });
    requirePositive("kailash.agent.health-scan-interval", healthScanInterval);
    requirePositive("kailash.agent.down-alert-threshold", downAlertThreshold);
    requirePositive(
        "kailash.agent.operation-retention-scan-interval", operationRetentionScanInterval);
    requirePositive("kailash.agent.reconcile-timeout", reconcileTimeout);
    requirePositive("kailash.agent.heartbeat-interval", heartbeatInterval);
    if (heartbeatInterval.compareTo(Duration.ofSeconds(60)) > 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.heartbeat-interval must be <= 60s, got: "
              + heartbeatInterval
              + "; set it to a whole number of seconds from 1s to 60s");
    }

    if (heartbeatInterval.getNano() != 0 || heartbeatInterval.getSeconds() < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.heartbeat-interval must be a whole number of seconds, got: "
              + heartbeatInterval
              + "; set it to a whole number of seconds from 1s to 60s");
    }
    requirePositive("kailash.agent.ping-silence", pingSilence);
    requirePositive("kailash.agent.probe-timeout", probeTimeout);
    if (heartbeatUnhealthyStrikes < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.heartbeat-unhealthy-strikes must be >= 1, got: "
              + heartbeatUnhealthyStrikes);
    }

  }

  private static String configurationKey(OperationType operationType) {
    return operationType.name().toLowerCase(Locale.ROOT);
  }

  private static void requirePositive(String key, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, key + " must be > 0, got: " + value);
    }
  }
}
