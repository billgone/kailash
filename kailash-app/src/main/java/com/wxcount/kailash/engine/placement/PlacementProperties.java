/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.placement")
public class PlacementProperties {

  private Duration affinityTtl = Duration.ofHours(24);

  private Duration affinityScanInterval = Duration.ofSeconds(60);

  public Duration getAffinityTtl() {
    return affinityTtl;
  }

  public void setAffinityTtl(Duration affinityTtl) {
    this.affinityTtl = affinityTtl;
  }

  public Duration getAffinityScanInterval() {
    return affinityScanInterval;
  }

  public void setAffinityScanInterval(Duration affinityScanInterval) {
    this.affinityScanInterval = affinityScanInterval;
  }

  @PostConstruct
  void validate() {
    if (affinityTtl == null || affinityTtl.isZero() || affinityTtl.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.placement.affinity-ttl must be a positive duration, got: " + affinityTtl);
    }
    if (affinityScanInterval == null
        || affinityScanInterval.isZero()
        || affinityScanInterval.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.placement.affinity-scan-interval must be a positive duration, got: "
              + affinityScanInterval);
    }
  }
}
