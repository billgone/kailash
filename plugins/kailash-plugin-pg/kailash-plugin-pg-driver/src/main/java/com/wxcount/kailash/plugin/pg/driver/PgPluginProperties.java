/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.pg")
public class PgPluginProperties {

  private List<String> extensions = List.of("ltree", "pg_trgm");

  private int maxCapacity = 50;

  private int poolSize = 4;

  private String dumpBinary = "pg_dump";

  public List<String> getExtensions() {
    return extensions;
  }

  public void setExtensions(List<String> extensions) {
    this.extensions = extensions;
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

  public int getPoolSize() {
    return poolSize;
  }

  public void setPoolSize(int poolSize) {
    this.poolSize = poolSize;
  }
}
