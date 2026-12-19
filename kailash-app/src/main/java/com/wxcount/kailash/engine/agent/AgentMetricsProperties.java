/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.agent-metrics")
public class AgentMetricsProperties {

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration pullInterval = Duration.ofSeconds(10);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration pullTimeout = Duration.ofSeconds(5);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration staleAfter = Duration.ofSeconds(30);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration failureLogInterval = Duration.ofMinutes(5);

  private long maxSnapshotBytes = 4L * 1024 * 1024;

  private int maxSnapshotFamilies = 2000;

  private int maxSnapshotPoints = 50_000;

  public Duration getPullInterval() {
    return pullInterval;
  }

  public void setPullInterval(Duration pullInterval) {
    this.pullInterval = pullInterval;
  }

  public Duration getPullTimeout() {
    return pullTimeout;
  }

  public void setPullTimeout(Duration pullTimeout) {
    this.pullTimeout = pullTimeout;
  }

  public Duration getStaleAfter() {
    return staleAfter;
  }

  public void setStaleAfter(Duration staleAfter) {
    this.staleAfter = staleAfter;
  }

  public Duration getFailureLogInterval() {
    return failureLogInterval;
  }

  public void setFailureLogInterval(Duration failureLogInterval) {
    this.failureLogInterval = failureLogInterval;
  }

  public long getMaxSnapshotBytes() {
    return maxSnapshotBytes;
  }

  public void setMaxSnapshotBytes(long maxSnapshotBytes) {
    this.maxSnapshotBytes = maxSnapshotBytes;
  }

  public int getMaxSnapshotFamilies() {
    return maxSnapshotFamilies;
  }

  public void setMaxSnapshotFamilies(int maxSnapshotFamilies) {
    this.maxSnapshotFamilies = maxSnapshotFamilies;
  }

  public int getMaxSnapshotPoints() {
    return maxSnapshotPoints;
  }

  public void setMaxSnapshotPoints(int maxSnapshotPoints) {
    this.maxSnapshotPoints = maxSnapshotPoints;
  }

  @PostConstruct
  public void validate() {
    if (pullInterval == null || pullInterval.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent-metrics.pull-interval must be >= 1s, got: " + pullInterval);
    }
    requirePositive("kailash.agent-metrics.pull-timeout", pullTimeout);
    requirePositive("kailash.agent-metrics.failure-log-interval", failureLogInterval);
    if (staleAfter == null || staleAfter.compareTo(pullInterval) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent-metrics.stale-after must be >= kailash.agent-metrics.pull-interval ("
              + pullInterval
              + "), got: "
              + staleAfter);
    }
    if (maxSnapshotBytes <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent-metrics.max-snapshot-bytes must be > 0, got: " + maxSnapshotBytes);
    }
    if (maxSnapshotFamilies <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent-metrics.max-snapshot-families must be > 0, got: " + maxSnapshotFamilies);
    }
    if (maxSnapshotPoints <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent-metrics.max-snapshot-points must be > 0, got: " + maxSnapshotPoints);
    }
  }

  private static void requirePositive(String key, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, key + " must be > 0, got: " + value);
    }
  }
}
