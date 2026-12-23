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

  private DataSize maxRequestSize = DataSize.ofMegabytes(8);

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

  public DataSize getMaxRequestSize() {
    return maxRequestSize;
  }

  public void setMaxRequestSize(DataSize maxRequestSize) {
    this.maxRequestSize = maxRequestSize;
  }

  @PostConstruct
  public void validate() {
    if (maxConnectionsPerSlot < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.cdp-relay.max-connections-per-slot must be at least 1, got: "
              + maxConnectionsPerSlot);
    }
    long frameBytes = maxFrameSize.toBytes();
    if (frameBytes < 1 || frameBytes > Integer.MAX_VALUE) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.cdp-relay.max-frame-size must be between 1B and "
              + DataSize.ofBytes(Integer.MAX_VALUE)
              + ", got: "
              + maxFrameSize);
    }
    long requestBytes = maxRequestSize.toBytes();
    if (requestBytes < 1 || requestBytes > Integer.MAX_VALUE) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.cdp-relay.max-request-size must be between 1B and "
              + DataSize.ofBytes(Integer.MAX_VALUE)
              + ", got: "
              + maxRequestSize);
    }
  }
}
