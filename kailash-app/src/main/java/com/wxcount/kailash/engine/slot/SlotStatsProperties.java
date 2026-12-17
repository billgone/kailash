/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.slot-stats")
public class SlotStatsProperties {

  @DurationUnit(ChronoUnit.MINUTES)
  private Duration sampleInterval = Duration.ofMinutes(5);

  private boolean enabled = true;

  @DurationUnit(ChronoUnit.DAYS)
  private Duration retention = Duration.ofDays(30);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration retentionScanInterval = Duration.ofHours(1);

  @DurationUnit(ChronoUnit.MINUTES)
  private Duration rollupInterval = Duration.ofMinutes(5);

  @PostConstruct
  public void validate() {
    if (sampleInterval.compareTo(Duration.ZERO) <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot-stats.sample-interval must be > 0, got: " + sampleInterval);
    }
    if (rollupInterval.compareTo(Duration.ZERO) <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot-stats.rollup-interval must be > 0, got: " + rollupInterval);
    }
    if (retentionScanInterval.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot-stats.retention-scan-interval must be >= 1s, got: "
              + retentionScanInterval);
    }
  }

  public Duration getSampleInterval() {
    return sampleInterval;
  }

  public void setSampleInterval(Duration sampleInterval) {
    this.sampleInterval = sampleInterval;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public Duration getRetention() {
    return retention;
  }

  public void setRetention(Duration retention) {
    this.retention = retention;
  }

  public Duration getRetentionScanInterval() {
    return retentionScanInterval;
  }

  public void setRetentionScanInterval(Duration retentionScanInterval) {
    this.retentionScanInterval = retentionScanInterval;
  }

  public Duration getRollupInterval() {
    return rollupInterval;
  }

  public void setRollupInterval(Duration rollupInterval) {
    this.rollupInterval = rollupInterval;
  }
}
