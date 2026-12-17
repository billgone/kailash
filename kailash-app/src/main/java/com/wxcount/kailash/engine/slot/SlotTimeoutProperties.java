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

@ConfigurationProperties(prefix = "kailash.slot")
public class SlotTimeoutProperties {

  @DurationUnit(ChronoUnit.HOURS)
  private Duration maxTimeout = Duration.ofHours(1);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration scanInterval = Duration.ofSeconds(60);

  @DurationUnit(ChronoUnit.MINUTES)
  private Duration transitionReconcile = Duration.ofMinutes(10);

  private int sweepBatchSize = 10;

  private int claimRetryAttempts = 3;

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration claimRetryBackoff = Duration.ofSeconds(5);

  public Duration getMaxTimeout() {
    return maxTimeout;
  }

  public void setMaxTimeout(Duration maxTimeout) {
    this.maxTimeout = maxTimeout;
  }

  public Duration getScanInterval() {
    return scanInterval;
  }

  public void setScanInterval(Duration scanInterval) {
    this.scanInterval = scanInterval;
  }

  public Duration getTransitionReconcile() {
    return transitionReconcile;
  }

  public void setTransitionReconcile(Duration transitionReconcile) {
    this.transitionReconcile = transitionReconcile;
  }

  public int getSweepBatchSize() {
    return sweepBatchSize;
  }

  public void setSweepBatchSize(int sweepBatchSize) {
    this.sweepBatchSize = sweepBatchSize;
  }

  public int getClaimRetryAttempts() {
    return claimRetryAttempts;
  }

  public void setClaimRetryAttempts(int claimRetryAttempts) {
    this.claimRetryAttempts = claimRetryAttempts;
  }

  public Duration getClaimRetryBackoff() {
    return claimRetryBackoff;
  }

  public void setClaimRetryBackoff(Duration claimRetryBackoff) {
    this.claimRetryBackoff = claimRetryBackoff;
  }

  @PostConstruct
  public void validate() {
    if (maxTimeout.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.max-timeout must be >= 1s, got: " + maxTimeout);
    }
    if (scanInterval.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.scan-interval must be >= 1s, got: " + scanInterval);
    }
    if (transitionReconcile.compareTo(scanInterval) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.transition-reconcile must be >= kailash.slot.scan-interval, got: "
              + transitionReconcile
              + " < "
              + scanInterval);
    }
    if (sweepBatchSize < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.sweep-batch-size must be >= 1, got: " + sweepBatchSize);
    }
    if (claimRetryAttempts < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.claim-retry-attempts must be >= 1, got: " + claimRetryAttempts);
    }
    if (claimRetryBackoff.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.claim-retry-backoff must be >= 0, got: " + claimRetryBackoff);
    }
  }
}
