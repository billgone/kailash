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
import com.zaxxer.hikari.HikariDataSource;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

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

    try (PgInstanceConnections.ConnectionLease lease = connections.leaseInstance(handle)) {
      assertThat(lease.jdbc()).isNotNull();
    }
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

    try (PgInstanceConnections.ConnectionLease first = connections.leaseInstance(handle);
        PgInstanceConnections.ConnectionLease second = connections.leaseInstance(handle)) {
      assertThat(second.jdbc()).isSameAs(first.jdbc());
    }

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

  @Test
  void retainOnly_closesReplacedPoolsAndKeepsCurrentPools() {
    InstanceHandle oldHandle = handle(INSTANCE_NAME, "old");
    InstanceHandle currentHandle = handle(INSTANCE_NAME, "current");
    HikariDataSource oldAdmin = mock(HikariDataSource.class);
    HikariDataSource oldProbe = mock(HikariDataSource.class);
    HikariDataSource currentAdmin = mock(HikariDataSource.class);
    HikariDataSource currentProbe = mock(HikariDataSource.class);
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> new JdbcTemplate(h.equals(oldHandle) ? oldAdmin : currentAdmin),
            h -> new JdbcTemplate(h.equals(oldHandle) ? oldProbe : currentProbe));

    try (PgInstanceConnections.ConnectionLease oldAdminLease =
            connections.leaseInstance(oldHandle);
        PgInstanceConnections.ConnectionLease oldProbeLease = connections.leaseProbe(oldHandle);
        PgInstanceConnections.ConnectionLease currentAdminLease =
            connections.leaseInstance(currentHandle);
        PgInstanceConnections.ConnectionLease currentProbeLease =
            connections.leaseProbe(currentHandle)) {
      connections.retainOnly(currentHandle);

      verify(oldAdmin, never()).close();
      verify(oldProbe, never()).close();
      verify(currentAdmin, never()).close();
      verify(currentProbe, never()).close();
    }
    verify(oldAdmin).close();
    verify(oldProbe).close();
    verify(currentAdmin, never()).close();
    verify(currentProbe, never()).close();
  }

  @Test
  void evict_closesOnlyRequestedHandle() {
    InstanceHandle oldHandle = handle(INSTANCE_NAME, "old");
    InstanceHandle currentHandle = handle(INSTANCE_NAME, "current");
    HikariDataSource oldAdmin = mock(HikariDataSource.class);
    HikariDataSource currentAdmin = mock(HikariDataSource.class);
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> new JdbcTemplate(h.equals(oldHandle) ? oldAdmin : currentAdmin),
            h -> mock(JdbcTemplate.class));

    try (PgInstanceConnections.ConnectionLease oldLease = connections.leaseInstance(oldHandle);
        PgInstanceConnections.ConnectionLease currentLease =
            connections.leaseInstance(currentHandle)) {
      connections.evict(oldHandle);
      verify(oldAdmin, never()).close();
      verify(currentAdmin, never()).close();
    }
    verify(oldAdmin).close();
    verify(currentAdmin, never()).close();
  }

  @Test
  void closedCacheEntryIsReplacedAndLeaseCloseIsIdempotent() {
    AtomicInteger factoryCalls = new AtomicInteger();
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> {
              factoryCalls.incrementAndGet();
              return mock(JdbcTemplate.class);
            },
            h -> mock(JdbcTemplate.class));
    InstanceHandle handle = handle(INSTANCE_NAME);
    try (PgInstanceConnections.ConnectionLease first = connections.leaseInstance(handle)) {
      assertThat(first.jdbc()).isNotNull();
      java.util.Map<InstanceHandle, Object> cache =
          (java.util.Map<InstanceHandle, Object>)
              org.springframework.test.util.ReflectionTestUtils.getField(
                  connections, "jdbcByInstance");
      Object entry = cache.get(handle);
      org.springframework.test.util.ReflectionTestUtils.setField(entry, "closed", true);
      try (PgInstanceConnections.ConnectionLease replacement = connections.leaseInstance(handle)) {
        assertThat(replacement.jdbc()).isNotNull();
        replacement.close();
      }
    }
    assertThat(factoryCalls).hasValue(2);
  }

  @Test
  void replacedPoolCloseFailureIsLoggedWithoutEscaping() {
    InstanceHandle oldHandle = handle(INSTANCE_NAME, "old");
    InstanceHandle currentHandle = handle(INSTANCE_NAME, "current");
    HikariDataSource oldAdmin = mock(HikariDataSource.class);
    HikariDataSource currentAdmin = mock(HikariDataSource.class);
    org.mockito.Mockito.doThrow(new IllegalStateException("close failed")).when(oldAdmin).close();
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> new JdbcTemplate(h.equals(oldHandle) ? oldAdmin : currentAdmin),
            h -> mock(JdbcTemplate.class));
    try (PgInstanceConnections.ConnectionLease oldLease = connections.leaseInstance(oldHandle);
        PgInstanceConnections.ConnectionLease currentLease =
            connections.leaseInstance(currentHandle)) {
      connections.retainOnly(currentHandle);
    }
    verify(oldAdmin).close();
    verify(currentAdmin, org.mockito.Mockito.never()).close();
    assertThat(logEvents.list)
        .anySatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("failed to close replaced"));
  }

  @Test
  void workerAndAdminFactories_andCaches_arePhysicallySeparate() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    AtomicInteger adminCalls = new AtomicInteger();
    AtomicInteger workerCalls = new AtomicInteger();
    JdbcTemplate admin = mock(JdbcTemplate.class);
    JdbcTemplate worker = mock(JdbcTemplate.class);
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> {
              adminCalls.incrementAndGet();
              return admin;
            },
            h -> mock(JdbcTemplate.class),
            h -> {
              workerCalls.incrementAndGet();
              return worker;
            });

    try (PgInstanceConnections.ConnectionLease adminFirst = connections.leaseInstance(handle);
        PgInstanceConnections.ConnectionLease adminSecond = connections.leaseInstance(handle);
        PgInstanceConnections.ConnectionLease workerFirst =
            connections.leaseWorkerInstance(handle);
        PgInstanceConnections.ConnectionLease workerSecond =
            connections.leaseWorkerInstance(handle)) {
      assertThat(adminFirst.jdbc()).isSameAs(admin);
      assertThat(adminSecond.jdbc()).isSameAs(admin);
      assertThat(workerFirst.jdbc()).isSameAs(worker);
      assertThat(workerSecond.jdbc()).isSameAs(worker);
      assertThat(workerFirst.jdbc()).isNotSameAs(adminFirst.jdbc());
    }
    assertThat(adminCalls).hasValue(1);
    assertThat(workerCalls).hasValue(1);
    assertThat(logEvents.list)
        .anySatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("new admin connection pool"))
        .anySatisfy(
            event ->
                assertThat(event.getFormattedMessage()).contains("new worker connection pool"));
  }

  @Test
  void constructor_nullWorkerJdbcFactory_throwsNpeNamingWorkerJdbcFactory() {
    assertThatThrownBy(
            () ->
                new PgInstanceConnections(
                    h -> mock(JdbcTemplate.class), h -> mock(JdbcTemplate.class), null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("workerJdbcFactory");
  }

  @Test
  void workerPoolConfig_hasIndependentSizeAndPoolName() {
    HikariConfig worker = PgInstanceConnections.workerPoolConfig(handle(INSTANCE_NAME), 4);
    HikariConfig admin = PgInstanceConnections.adminPoolConfig(handle(INSTANCE_NAME), 8);
    assertThat(worker.getMaximumPoolSize()).isEqualTo(4);
    assertThat(worker.getPoolName()).isEqualTo("pg-" + INSTANCE_NAME + "-worker");
    assertThat(worker.getJdbcUrl()).isEqualTo(admin.getJdbcUrl());
    assertThat(worker.getMinimumIdle()).isZero();
    assertThat(worker.getIdleTimeout()).isEqualTo(60_000L);
  }

  @Test
  void workerPoolConfig_nonPositiveSizeFailsFast() {
    assertThatThrownBy(() -> PgInstanceConnections.workerPoolConfig(handle(INSTANCE_NAME), 0))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("worker-pool-size");
  }

  @Test
  void retainAndEvict_coverWorkerPoolAndWaitForLastLease() {
    InstanceHandle oldHandle = handle(INSTANCE_NAME, "old");
    InstanceHandle currentHandle = handle(INSTANCE_NAME, "current");
    HikariDataSource oldWorker = mock(HikariDataSource.class);
    HikariDataSource currentWorker = mock(HikariDataSource.class);
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> mock(JdbcTemplate.class),
            h -> mock(JdbcTemplate.class),
            h -> new JdbcTemplate(h.equals(oldHandle) ? oldWorker : currentWorker));
    try (PgInstanceConnections.ConnectionLease ignored = connections.leaseInstance(currentHandle)) {
      PgInstanceConnections.ConnectionLease first = connections.leaseWorkerInstance(oldHandle);
      PgInstanceConnections.ConnectionLease second = connections.leaseWorkerInstance(oldHandle);
      connections.retainOnly(currentHandle);
      first.close();
      verify(oldWorker, never()).close();
      second.close();
      verify(oldWorker).close();
      connections.evict(oldHandle);
      verify(oldWorker).close();
    }
    try (PgInstanceConnections.ConnectionLease current =
        connections.leaseWorkerInstance(currentHandle)) {
      assertThat(current.jdbc()).isNotNull();
    }
    verify(currentWorker, never()).close();
  }

  @Test
  void workerLease_addressRotationUsesMatchingHandlePool() {
    InstanceHandle oldHandle = handle(INSTANCE_NAME, "old");
    InstanceHandle newHandle = handle(INSTANCE_NAME, "new");
    JdbcTemplate oldWorker = mock(JdbcTemplate.class);
    JdbcTemplate newWorker = mock(JdbcTemplate.class);
    PgInstanceConnections connections =
        new PgInstanceConnections(
            h -> mock(JdbcTemplate.class),
            h -> mock(JdbcTemplate.class),
            h -> h.equals(oldHandle) ? oldWorker : newWorker);
    try (PgInstanceConnections.ConnectionLease oldLease =
        connections.leaseWorkerInstance(oldHandle)) {
      connections.retainOnly(newHandle);
      assertThat(oldLease.jdbc()).isSameAs(oldWorker);
      try (PgInstanceConnections.ConnectionLease newLease =
          connections.leaseWorkerInstance(newHandle)) {
        assertThat(newLease.jdbc()).isSameAs(newWorker);
      }
    }
    connections.evict(oldHandle);
    assertThat(PgInstanceConnections.workerPoolConfig(oldHandle, 4).getJdbcUrl())
        .isEqualTo(oldHandle.endpoint());
    assertThat(PgInstanceConnections.workerPoolConfig(newHandle, 4).getJdbcUrl())
        .isEqualTo(newHandle.endpoint());
  }

  private static InstanceHandle handle(String name) {
    return handle(name, "default");
  }

  private static InstanceHandle handle(String name, String endpointSuffix) {
    return new InstanceHandle(
        name,
        "postgresql",
        "18",
        "jdbc:postgresql://ut" + endpointSuffix + ":5432/kailash",
        null,
        new SlotCredentials("kailash", "kailash", null),
        Map.of());
  }
}
