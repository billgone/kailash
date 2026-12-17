/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.audit")
public class AuditRetentionProperties {

  @DurationUnit(ChronoUnit.HOURS)
  private Duration retention = Duration.ofHours(720);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration retentionScanInterval = Duration.ofHours(1);

  @PostConstruct
  public void validate() {
    if (retentionScanInterval.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.audit.retention-scan-interval must be >= 1s, got: " + retentionScanInterval);
    }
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
}
