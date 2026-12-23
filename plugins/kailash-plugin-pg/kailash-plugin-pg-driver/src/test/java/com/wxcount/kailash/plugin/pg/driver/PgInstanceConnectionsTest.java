/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.zaxxer.hikari.HikariConfig;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PgInstanceConnectionsTest {

  private static final String INSTANCE_NAME = "ut-pg-conn";

  private Logger connectionsLogger;

  private ListAppender<ILoggingEvent> logEvents;

  @BeforeEach
  void attachLogAppender() {
    connectionsLogger = (Logger) LoggerFactory.getLogger(PgInstanceConnections.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    connectionsLogger.addAppender(logEvents);
  }

  @AfterEach
  void detachLogAppender() {
    connectionsLogger.detachAppender(logEvents);
    logEvents.stop();
  }

  @Test
  void forInstance_cacheMiss_logsNewPoolWithInstanceName() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    AtomicInteger factoryCalls = new AtomicInteger();
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> {
              factoryCalls.incrementAndGet();
              return mock(JdbcTemplate.class);
            },
            h -> mock(JdbcTemplate.class));

    JdbcTemplate jdbc = connections.forInstance(handle);

    assertThat(jdbc).isNotNull();
    assertThat(factoryCalls).hasValue(1);
    assertThat(logEvents.list)
        .hasSize(1)
        .allSatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[pg-driver] new admin connection pool for instance=" + INSTANCE_NAME);
            });
  }

  @Test
  void forInstance_cacheHit_doesNotLogAgain() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    AtomicInteger factoryCalls = new AtomicInteger();
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> {
              factoryCalls.incrementAndGet();
              return mock(JdbcTemplate.class);
            },
            h -> mock(JdbcTemplate.class));

    connections.forInstance(handle);
    connections.forInstance(handle);

    assertThat(factoryCalls).hasValue(1);
    assertThat(logEvents.list).hasSize(1);
  }

  @Test
  void constructor_nullJdbcFactory_throwsNpeNamingJdbcFactory() {
    assertThatThrownBy(() -> new PgInstanceConnections(null, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("jdbcFactory");
  }

  @Test
  void constructor_nullProbeJdbcFactory_throwsNpeNamingProbeJdbcFactory() {
    assertThatThrownBy(() -> new PgInstanceConnections(h -> mock(JdbcTemplate.class), null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("probeJdbcFactory");
  }

  @Test
  void probeJdbcTemplate_singleConnectionPoolParams() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    HikariConfig config = PgInstanceConnections.probePoolConfig(handle);

    assertThat(config.getMaximumPoolSize()).isEqualTo(1);
    assertThat(config.getMinimumIdle()).isEqualTo(0);
    assertThat(config.getIdleTimeout()).isEqualTo(60_000L);
    assertThat(config.getPoolName()).isEqualTo("pg-" + INSTANCE_NAME + "-probe");

    assertThat(config.getJdbcUrl()).isEqualTo(handle.endpoint());
    assertThat(config.getUsername()).isEqualTo("kailash");
    assertThat(config.getConnectionTimeout()).isEqualTo(5_000L);
    assertThat(config.getDataSourceProperties())
        .containsEntry("connectTimeout", "5")
        .containsEntry("socketTimeout", "10");
  }

  @Test
  void probeAndAdminPools_differOnlyInSize() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    HikariConfig probe = PgInstanceConnections.probePoolConfig(handle);
    HikariConfig admin = PgInstanceConnections.adminPoolConfig(handle, 4);

    assertThat(probe.getMaximumPoolSize()).isEqualTo(1);
    assertThat(admin.getMaximumPoolSize()).isEqualTo(4);

    assertThat(probe.getJdbcUrl()).isEqualTo(admin.getJdbcUrl());
    assertThat(probe.getUsername()).isEqualTo(admin.getUsername());
    assertThat(probe.getConnectionTimeout()).isEqualTo(admin.getConnectionTimeout());
    assertThat(probe.getIdleTimeout()).isEqualTo(admin.getIdleTimeout());
  }

  @Test
  void adminPoolConfig_poolSizeConfigurable() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    HikariConfig admin = PgInstanceConnections.adminPoolConfig(handle, 16);

    assertThat(admin.getMaximumPoolSize()).isEqualTo(16);

    HikariConfig defaultPool = PgInstanceConnections.adminPoolConfig(handle, 4);
    assertThat(admin.getJdbcUrl()).isEqualTo(defaultPool.getJdbcUrl());
    assertThat(admin.getConnectionTimeout()).isEqualTo(defaultPool.getConnectionTimeout());
  }

  @Test
  void adminPoolConfig_poolSizeBelowOne_failsFast() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> PgInstanceConnections.adminPoolConfig(handle, 0))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("kailash.plugin.pg.pool-size");
  }

  @Test
  void adminJdbcTemplate_poolSizeBelowOne_failsFast() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> PgInstanceConnections.adminJdbcTemplate(handle, 0))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("kailash.plugin.pg.pool-size");
  }

  private static InstanceHandle handle(String name) {
    return new InstanceHandle(
        name,
        "postgresql",
        "18",
        "jdbc:postgresql://ut:5432/kailash",
        null,
        new SlotCredentials("kailash", "kailash", null),
        Map.of());
  }
}
