/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.mysql")
public class MysqlPluginProperties {

  private long snapshotMaxBytes = 512L * 1024 * 1024;

  private int maxCapacity = 50;

  private String dumpBinary = "mysqldump";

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

  public String getDumpBinary() {
    return dumpBinary;
  }

  public void setDumpBinary(String dumpBinary) {
    this.dumpBinary = dumpBinary;
  }
}
