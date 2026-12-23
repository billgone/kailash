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
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
final class PgInstanceConnections {

  static final int POOL_MAX_SIZE = 4;

  private static final long POOL_IDLE_TIMEOUT_MS = 60_000L;

  private static final int PROBE_POOL_MAX_SIZE = 1;

  private final ConcurrentMap<InstanceHandle, JdbcTemplate> jdbcByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, JdbcTemplate> jdbcFactory;

  private final Function<InstanceHandle, JdbcTemplate> probeJdbcFactory;

  private final ConcurrentMap<InstanceHandle, JdbcTemplate> probeJdbcByInstance =
      new ConcurrentHashMap<>();

  PgInstanceConnections(
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory) {
    this.jdbcFactory = Objects.requireNonNull(jdbcFactory, "jdbcFactory");
    this.probeJdbcFactory = Objects.requireNonNull(probeJdbcFactory, "probeJdbcFactory");
  }

  JdbcTemplate forInstance(InstanceHandle instance) {
    return jdbcByInstance.computeIfAbsent(
        instance,
        k -> {
          JdbcTemplate jdbc = jdbcFactory.apply(k);
          log.info("[pg-driver] new admin connection pool for instance={}", k.name());
          return jdbc;
        });
  }

  JdbcTemplate forProbe(InstanceHandle instance) {
    return probeJdbcByInstance.computeIfAbsent(instance, probeJdbcFactory::apply);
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
    if (poolSize < 1) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "kailash.plugin.pg.pool-size must be >= 1, got: " + poolSize);
    }
    HikariConfig config = adminPoolConfig(instance, poolSize);
    return wrapJdbcTemplate(config);
  }

  static JdbcTemplate probeJdbcTemplate(InstanceHandle instance) {
    return wrapJdbcTemplate(probePoolConfig(instance));
  }

  static HikariConfig adminPoolConfig(InstanceHandle instance, int poolSize) {
    if (poolSize < 1) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "kailash.plugin.pg.pool-size must be >= 1, got: " + poolSize);
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("pg-" + instance.name());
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
