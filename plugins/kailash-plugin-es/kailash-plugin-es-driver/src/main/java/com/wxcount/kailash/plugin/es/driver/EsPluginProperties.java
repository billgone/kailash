/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.elasticsearch")
public class EsPluginProperties {

  private long snapshotMaxBytes = 512L * 1024 * 1024;

  private int maxCapacity = 50;

  public long getSnapshotMaxBytes() {
    return snapshotMaxBytes;
  }

  public void setSnapshotMaxBytes(long snapshotMaxBytes) {
    this.snapshotMaxBytes = snapshotMaxBytes;
  }

  public int getMaxCapacity() {
    return maxCapacity;
  }

  public void setMaxCapacity(int maxCapacity) {
    this.maxCapacity = maxCapacity;
  }
}
