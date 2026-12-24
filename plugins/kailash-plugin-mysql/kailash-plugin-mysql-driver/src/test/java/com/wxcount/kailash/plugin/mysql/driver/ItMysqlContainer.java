/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.PullPolicy;
import org.testcontainers.utility.DockerImageName;

@Slf4j
public final class ItMysqlContainer {

  private static final String MYSQL_OFFICIAL_REPO = "mysql";

  private static final String ROOT_USER = "root";

  static final String ROOT_PASSWORD = requireEnv("MYSQL_ROOT_PASSWORD");

  private static final int MAX_CONNECTIONS = 300;

  private static final int STARTUP_TIMEOUT_SECONDS = 240;

  private final String image;

  private final MySQLContainer<?> container;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile DataSource dataSource;

  public ItMysqlContainer(String image) {
    this.image = image;
    this.container =
        new MySQLContainer<>(
                DockerImageName.parse(image).asCompatibleSubstituteFor(MYSQL_OFFICIAL_REPO))

            .withImagePullPolicy(PullPolicy.defaultPolicy())

            .withTmpFs(java.util.Map.of("/var/lib/mysql", "rw,size=512m"))

            .withUsername(ROOT_USER)
            .withPassword(ROOT_PASSWORD)

            .withCommand(
                "--max-connections=" + MAX_CONNECTIONS, "--log-bin-trust-function-creators=1")

            .waitingFor(Wait.forHealthcheck())
            .withStartupTimeout(Duration.ofSeconds(STARTUP_TIMEOUT_SECONDS));
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void start() {

    if (container.isRunning() && dataSource != null) {
      return;
    }
    log.info("[it-mysql] starting MySQL container, image={}", image);
    synchronized (this) {

      if (container.isRunning() && dataSource != null) {
        return;
      }
      container.start();
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("it-mysql-pool-" + container.getMappedPort(3306));
    config.setJdbcUrl(container.getJdbcUrl());
    config.setUsername(container.getUsername());
    config.setPassword(container.getPassword());
    config.setMaximumPoolSize(4);
    this.dataSource = new HikariDataSource(config);
    log.info("[it-mysql] started, image={}, endpoint={}", image, getEndpoint());
  }

  public String getEndpoint() {

    String jdbcUrl = container.getJdbcUrl();
    return jdbcUrl.substring(0, jdbcUrl.lastIndexOf('/') + 1);
  }

  public MySQLContainer<?> getContainer() {
    return container;
  }

  public DataSource getDataSource() {
    return dataSource;
  }

  private static String requireEnv(String name) {
    String value = System.getenv(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "env "
              + name
              + " is not set — IT MySQL container refuses to start (no fallback, no default value guessed)");
    }
    return value;
  }

  @SuppressWarnings("PMD.NullAssignment")
  public void stop() {
    if (container.isRunning()) {
      container.stop();
    }
    dataSource = null;
  }
}
