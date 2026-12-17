/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis.driver;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.redis")
public class RedisPluginProperties {

  private long snapshotMaxBytes = 512L * 1024 * 1024;

  public long getSnapshotMaxBytes() {
    return snapshotMaxBytes;
  }

  public void setSnapshotMaxBytes(long snapshotMaxBytes) {
    this.snapshotMaxBytes = snapshotMaxBytes;
  }
}
