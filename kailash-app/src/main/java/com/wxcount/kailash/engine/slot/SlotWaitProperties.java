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
public class SlotWaitProperties {

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration waitTimeout = Duration.ofMinutes(10);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration waitPollInterval = Duration.ofSeconds(5);

  public Duration getWaitTimeout() {
    return waitTimeout;
  }

  public void setWaitTimeout(Duration waitTimeout) {
    this.waitTimeout = waitTimeout;
  }

  public Duration getWaitPollInterval() {
    return waitPollInterval;
  }

  public void setWaitPollInterval(Duration waitPollInterval) {
    this.waitPollInterval = waitPollInterval;
  }

  @PostConstruct
  public void validate() {
    if (waitTimeout == null || waitTimeout.isNegative() || waitTimeout.isZero()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.wait-timeout must be > 0, got: " + waitTimeout);
    }
    if (waitPollInterval == null || waitPollInterval.isNegative() || waitPollInterval.isZero()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.slot.wait-poll-interval must be > 0, got: " + waitPollInterval);
    }
  }
}
