/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties(prefix = "kailash.cdp-relay")
public class RelayProperties {

  private DataSize maxFrameSize = DataSize.ofMegabytes(64);

  private int maxConnectionsPerSlot = 4;

  public int getMaxConnectionsPerSlot() {
    return maxConnectionsPerSlot;
  }

  public void setMaxConnectionsPerSlot(int maxConnectionsPerSlot) {
    this.maxConnectionsPerSlot = maxConnectionsPerSlot;
  }

  public DataSize getMaxFrameSize() {
    return maxFrameSize;
  }

  public void setMaxFrameSize(DataSize maxFrameSize) {
    this.maxFrameSize = maxFrameSize;
  }

  @PostConstruct
  public void validate() {
    if (maxConnectionsPerSlot < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.cdp-relay.max-connections-per-slot must be at least 1, got: "
              + maxConnectionsPerSlot);
    }
    long bytes = maxFrameSize.toBytes();
    if (bytes < 1 || bytes > Integer.MAX_VALUE) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.cdp-relay.max-frame-size must be between 1B and "
              + DataSize.ofBytes(Integer.MAX_VALUE)
              + ", got: "
              + maxFrameSize);
    }
  }
}
