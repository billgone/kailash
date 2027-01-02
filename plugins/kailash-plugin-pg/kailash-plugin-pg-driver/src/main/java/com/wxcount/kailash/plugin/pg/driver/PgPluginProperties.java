/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.pg")
public class PgPluginProperties {

  private List<String> extensions = List.of("ltree", "pg_trgm");

  private int maxCapacity = 50;

  private int poolSize = 8;

  private int workerPoolSize = 8;

  private String dumpBinary = "pg_dump";

  @PostConstruct
  public void validate() {
    if (poolSize < 3) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.plugin.pg.pool-size must be >= 3, got: " + poolSize);
    }
    if (workerPoolSize <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.plugin.pg.worker-pool-size must be > 0, got: " + workerPoolSize);
    }
  }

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

  public int getWorkerPoolSize() {
    return workerPoolSize;
  }

  public void setWorkerPoolSize(int workerPoolSize) {
    this.workerPoolSize = workerPoolSize;
  }
}
