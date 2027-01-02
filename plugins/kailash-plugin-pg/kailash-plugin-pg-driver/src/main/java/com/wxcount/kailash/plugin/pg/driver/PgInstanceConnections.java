/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
final class PgInstanceConnections {

  static final int POOL_MAX_SIZE = 8;

  static final int WORKER_POOL_MAX_SIZE = 8;

  private static final long POOL_IDLE_TIMEOUT_MS = 60_000L;

  private static final int PROBE_POOL_MAX_SIZE = 1;

  private final ConcurrentMap<InstanceHandle, PoolEntry> jdbcByInstance = new ConcurrentHashMap<>();

  private final Function<InstanceHandle, JdbcTemplate> jdbcFactory;

  private final Function<InstanceHandle, JdbcTemplate> workerJdbcFactory;

  private final ConcurrentMap<InstanceHandle, PoolEntry> workerJdbcByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, JdbcTemplate> probeJdbcFactory;

  private final ConcurrentMap<InstanceHandle, PoolEntry> probeJdbcByInstance =
      new ConcurrentHashMap<>();

  PgInstanceConnections(
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory) {
    this(jdbcFactory, probeJdbcFactory, jdbcFactory);
  }

  PgInstanceConnections(
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      Function<InstanceHandle, JdbcTemplate> workerJdbcFactory) {
    this.jdbcFactory = Objects.requireNonNull(jdbcFactory, "jdbcFactory");
    this.probeJdbcFactory = Objects.requireNonNull(probeJdbcFactory, "probeJdbcFactory");
    this.workerJdbcFactory = Objects.requireNonNull(workerJdbcFactory, "workerJdbcFactory");
  }

  ConnectionLease leaseInstance(InstanceHandle instance) {
    return lease(jdbcByInstance, instance, jdbcFactory, "admin", true);
  }

  ConnectionLease leaseWorkerInstance(InstanceHandle instance) {
    return lease(workerJdbcByInstance, instance, workerJdbcFactory, "worker", true);
  }

  ConnectionLease leaseProbe(InstanceHandle instance) {
    return lease(probeJdbcByInstance, instance, probeJdbcFactory, "probe", false);
  }

  void retainOnly(InstanceHandle current) {
    jdbcByInstance.forEach(
        (key, value) -> {
          if (sameNameDifferentHandle(current, key)) {
            evict(jdbcByInstance, key, value, "admin");
          }
        });
    workerJdbcByInstance.forEach(
        (key, value) -> {
          if (sameNameDifferentHandle(current, key)) {
            evict(workerJdbcByInstance, key, value, "worker");
          }
        });
    probeJdbcByInstance.forEach(
        (key, value) -> {
          if (sameNameDifferentHandle(current, key)) {
            evict(probeJdbcByInstance, key, value, "probe");
          }
        });
  }

  void evict(InstanceHandle instance) {
    evict(jdbcByInstance, instance, "admin");
    evict(workerJdbcByInstance, instance, "worker");
    evict(probeJdbcByInstance, instance, "probe");
  }

  private static boolean sameNameDifferentHandle(InstanceHandle current, InstanceHandle candidate) {
    return current.name().equals(candidate.name()) && !current.equals(candidate);
  }

  private static void evict(
      ConcurrentMap<InstanceHandle, PoolEntry> cache, InstanceHandle key, String poolKind) {
    PoolEntry entry = cache.remove(key);
    if (entry != null) {
      retire(entry, key, poolKind);
    }
  }

  private static void evict(
      ConcurrentMap<InstanceHandle, PoolEntry> cache,
      InstanceHandle key,
      PoolEntry expected,
      String poolKind) {
    if (cache.remove(key, expected)) {
      retire(expected, key, poolKind);
    }
  }

  private static ConnectionLease lease(
      ConcurrentMap<InstanceHandle, PoolEntry> cache,
      InstanceHandle instance,
      Function<InstanceHandle, JdbcTemplate> factory,
      String poolKind,
      boolean logCreation) {
    while (true) {
      PoolEntry entry =
          cache.compute(
              instance,
              (key, current) -> {
                if (current != null) {
                  return current;
                }
                JdbcTemplate jdbc = factory.apply(key);
                if (logCreation) {
                  log.info(
                      "[pg-driver] new {} connection pool for instance={}", poolKind, key.name());
                }
                return new PoolEntry(jdbc);
              });
      entry.lock.lock();
      try {
        if (entry.closed) {
          cache.remove(instance, entry);
          continue;
        }
        entry.leases++;
        return new ConnectionLease(cache, instance, entry, poolKind);
      } finally {
        entry.lock.unlock();
      }
    }
  }

  private static void retire(PoolEntry entry, InstanceHandle instance, String poolKind) {
    boolean close;
    entry.lock.lock();
    try {
      entry.retired = true;
      close = entry.leases == 0 && !entry.closed;
      if (close) {
        entry.closed = true;
      }
    } finally {
      entry.lock.unlock();
    }
    if (close) {
      closePool(instance, entry.jdbc, poolKind);
    }
  }

  private static void closePool(InstanceHandle instance, JdbcTemplate jdbc, String poolKind) {
    DataSource dataSource = jdbc.getDataSource();
    if (!(dataSource instanceof HikariDataSource hikari)) {
      return;
    }
    try (HikariDataSource ignored = hikari) {
      log.info(
          "[pg-driver] closed replaced {} connection pool, instance={}", poolKind, instance.name());
    } catch (RuntimeException e) {
      log.warn(
          "[pg-driver] failed to close replaced {} connection pool, instance={}",
          poolKind,
          instance.name(),
          e);
    }
  }

  private static final class PoolEntry {
    private final JdbcTemplate jdbc;
    private final ReentrantLock lock = new ReentrantLock();
    private int leases;
    private boolean retired;
    private boolean closed;

    private PoolEntry(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }
  }

  static final class ConnectionLease implements AutoCloseable {
    private final ConcurrentMap<InstanceHandle, PoolEntry> cache;
    private final InstanceHandle instance;
    private final PoolEntry entry;
    private final String poolKind;
    private boolean returned;

    private ConnectionLease(
        ConcurrentMap<InstanceHandle, PoolEntry> cache,
        InstanceHandle instance,
        PoolEntry entry,
        String poolKind) {
      this.cache = cache;
      this.instance = instance;
      this.entry = entry;
      this.poolKind = poolKind;
    }

    JdbcTemplate jdbc() {
      return entry.jdbc;
    }

    @Override
    public void close() {
      boolean closePool;
      entry.lock.lock();
      try {
        if (returned) {
          return;
        }
        returned = true;
        entry.leases--;
        closePool = entry.retired && entry.leases == 0 && !entry.closed;
        if (closePool) {
          entry.closed = true;
          cache.remove(instance, entry);
        }
      } finally {
        entry.lock.unlock();
      }
      if (closePool) {
        closePool(instance, entry.jdbc, poolKind);
      }
    }
  }

  static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  static JdbcTemplate adminJdbcTemplate(InstanceHandle instance, int poolSize) {
    if (poolSize < 3) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "kailash.plugin.pg.pool-size must be >= 3, got: " + poolSize);
    }
    HikariConfig config = adminPoolConfig(instance, poolSize);
    return wrapJdbcTemplate(config);
  }

  static JdbcTemplate probeJdbcTemplate(InstanceHandle instance) {
    return wrapJdbcTemplate(probePoolConfig(instance));
  }

  static HikariConfig adminPoolConfig(InstanceHandle instance, int poolSize) {
    if (poolSize < 3) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "kailash.plugin.pg.pool-size must be >= 3, got: " + poolSize);
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("pg-" + instance.name());
    applyConnectionConfig(config, instance);
    config.setMaximumPoolSize(poolSize);
    return config;
  }

  static JdbcTemplate workerJdbcTemplate(InstanceHandle instance, int poolSize) {
    return wrapJdbcTemplate(workerPoolConfig(instance, poolSize));
  }

  static HikariConfig workerPoolConfig(InstanceHandle instance, int poolSize) {
    if (poolSize <= 0) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "kailash.plugin.pg.worker-pool-size must be > 0, got: " + poolSize);
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("pg-" + instance.name() + "-worker");
    applyConnectionConfig(config, instance);
    config.setMaximumPoolSize(poolSize);
    return config;
  }

  static HikariConfig probePoolConfig(InstanceHandle instance) {
    HikariConfig config = new HikariConfig();
    config.setPoolName("pg-" + instance.name() + "-probe");
    applyConnectionConfig(config, instance);
    config.setMaximumPoolSize(PROBE_POOL_MAX_SIZE);
    return config;
  }

  static void applyConnectionConfig(HikariConfig config, InstanceHandle instance) {
    config.setJdbcUrl(instance.endpoint());
    config.setUsername(instance.adminCredentials().username());
    config.setPassword(instance.adminCredentials().password());
    config.setMinimumIdle(0);
    config.setIdleTimeout(POOL_IDLE_TIMEOUT_MS);

    config.setConnectionTimeout(5000);
    config.addDataSourceProperty("connectTimeout", "5");
    config.addDataSourceProperty("socketTimeout", "10");
  }

  private static JdbcTemplate wrapJdbcTemplate(HikariConfig config) {
    JdbcTemplate jdbcTemplate = new JdbcTemplate(new HikariDataSource(config));
    jdbcTemplate.setQueryTimeout(5);
    return jdbcTemplate;
  }
}
