/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.it.ItInfraImages;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.PullPolicy;
import org.testcontainers.utility.DockerImageName;

@Slf4j
public final class SharedPgContainer {

  private static final String PG_OFFICIAL_REPO = "postgres";

  private static final String DATABASE_NAME = "kailash";

  static final String DATABASE_USER = "kailash";

  static final String DATABASE_PASSWORD = "kailash";

  private static final int MAX_CONNECTIONS = 300;

  private static final int STARTUP_TIMEOUT_SECONDS = 180;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private static volatile SharedPgContainer instance;

  private final PostgreSQLContainer<?> container;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile DataSource dataSource;

  private SharedPgContainer() {
    String image = ItInfraImages.postgres();
    this.container =
        new PostgreSQLContainer<>(
                DockerImageName.parse(image).asCompatibleSubstituteFor(PG_OFFICIAL_REPO))

            .withImagePullPolicy(PullPolicy.defaultPolicy())

            .withTmpFs(java.util.Map.of("/var/lib/postgresql", "rw,size=512m"))
            .withDatabaseName(DATABASE_NAME)
            .withUsername(DATABASE_USER)
            .withPassword(DATABASE_PASSWORD)

            .withCommand("postgres", "-c", "max_connections=" + MAX_CONNECTIONS)

            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 1))
            .withStartupTimeout(Duration.ofSeconds(STARTUP_TIMEOUT_SECONDS));
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public static SharedPgContainer getInstance() {
    if (instance == null) {
      synchronized (SharedPgContainer.class) {
        if (instance == null) {
          instance = new SharedPgContainer();
        }
      }
    }
    return instance;
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void start() {

    if (container.isRunning() && dataSource != null) {
      return;
    }
    log.info("[shared-pg] starting PG container, image={}", ItInfraImages.postgres());
    synchronized (SharedPgContainer.class) {

      if (container.isRunning() && dataSource != null) {
        return;
      }
      container.start();
    }

    String jdbcUrl = container.getJdbcUrl();
    if (jdbcUrl.contains("?")) {
      jdbcUrl = jdbcUrl + "&sslmode=disable";
    } else {
      jdbcUrl = jdbcUrl + "?sslmode=disable";
    }
    waitForPostgresReady(jdbcUrl);

    HikariConfig config = new HikariConfig();
    config.setPoolName("shared-pg-pool");
    config.setJdbcUrl(jdbcUrl);
    config.setUsername(container.getUsername());
    config.setPassword(container.getPassword());
    config.setMaximumPoolSize(4);
    this.dataSource = new HikariDataSource(config);
    log.info("[shared-pg] started, endpoint={}", getEndpoint());
  }

  private void waitForPostgresReady(String jdbcUrl) {

    java.util.Properties props = new java.util.Properties();
    props.setProperty("user", container.getUsername());
    props.setProperty("password", container.getPassword());
    long deadline = System.currentTimeMillis() + 180_000;
    while (System.currentTimeMillis() < deadline) {
      try (var conn = java.sql.DriverManager.getConnection(jdbcUrl, props)) {
        conn.createStatement().execute("SELECT 1");
        return;
      } catch (Exception e) {
        try {
          Thread.sleep(500);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          return;
        }
      }
    }
    throw new IllegalStateException(
        "[shared-pg] PG not ready after 180s (recovery/initialization window exceeded)");
  }

  public String getEndpoint() {
    return container.getJdbcUrl();
  }

  public PostgreSQLContainer<?> getContainer() {
    return container;
  }

  public DataSource getDataSource() {
    return dataSource;
  }

  @SuppressWarnings("PMD.NullAssignment")
  public void stop() {
    if (container.isRunning()) {
      container.stop();
    }
    dataSource = null;
  }
}
