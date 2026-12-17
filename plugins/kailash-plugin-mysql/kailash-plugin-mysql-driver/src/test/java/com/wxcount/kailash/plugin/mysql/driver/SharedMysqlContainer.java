/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.it.ItInfraImages;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.testcontainers.containers.MySQLContainer;

@Slf4j
public final class SharedMysqlContainer {

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private static volatile SharedMysqlContainer instance;

  private final ItMysqlContainer delegate;

  private SharedMysqlContainer() {

    this.delegate = new ItMysqlContainer(ItInfraImages.mysql());
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public static SharedMysqlContainer getInstance() {
    if (instance == null) {
      synchronized (SharedMysqlContainer.class) {
        if (instance == null) {
          instance = new SharedMysqlContainer();
        }
      }
    }
    return instance;
  }

  public void start() {
    delegate.start();
  }

  public String getEndpoint() {
    return delegate.getEndpoint();
  }

  public MySQLContainer<?> getContainer() {
    return delegate.getContainer();
  }

  public DataSource getDataSource() {
    return delegate.getDataSource();
  }

  public ItMysqlContainer asItContainer() {
    return delegate;
  }

  public void stop() {
    delegate.stop();
  }
}
