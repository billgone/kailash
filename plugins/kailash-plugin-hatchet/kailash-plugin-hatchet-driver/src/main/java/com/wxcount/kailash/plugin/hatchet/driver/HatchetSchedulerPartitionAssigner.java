/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;

@SuppressWarnings("PMD.CloseResource")
@Slf4j
public final class HatchetSchedulerPartitionAssigner implements AutoCloseable {

  public static final String ATTR_META_PG_JDBC_URL = "metaPgJdbcUrl";

  public static final String ATTR_META_PG_USERNAME = "metaPgUsername";

  public static final String ATTR_META_PG_PASSWORD = "metaPgPassword";

  private static final long META_PG_IDLE_TIMEOUT_MS = 60_000;

  static final String ASSIGN_SCHEDULER_PARTITION_SQL =
      "UPDATE \"Tenant\" SET \"schedulerPartitionId\" ="
          + " (SELECT id FROM \"SchedulerPartition\" WHERE \"lastHeartbeat\" > (NOW() AT TIME ZONE"
          + " 'UTC') - INTERVAL '1 minute' LIMIT 1) WHERE \"id\" = ?::uuid";

  private final ConcurrentMap<InstanceHandle, DataSource> metaPgByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, DataSource> metaPgFactory;

  public HatchetSchedulerPartitionAssigner() {
    this(HatchetSchedulerPartitionAssigner::productionMetaPgPool);
  }

  public HatchetSchedulerPartitionAssigner(Function<InstanceHandle, DataSource> metaPgFactory) {
    this.metaPgFactory = metaPgFactory;
  }

  public static DataSource productionMetaPgPool(InstanceHandle instance) {
    Map<String, String> attrs = instance.attributes();
    String jdbcUrl = attrs.get(ATTR_META_PG_JDBC_URL);
    String username = attrs.get(ATTR_META_PG_USERNAME);
    String password = attrs.get(ATTR_META_PG_PASSWORD);
    if (jdbcUrl == null || username == null || password == null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "hatchet instance attributes require the full "
              + ATTR_META_PG_JDBC_URL
              + "/"
              + ATTR_META_PG_USERNAME
              + "/"
              + ATTR_META_PG_PASSWORD
              + " trio (acquire's scheduler partition assignment depends on it; currently missing"
              + " at least one key): instance "
              + instance.name());
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("hatchet-meta-pg-" + instance.name());
    config.setJdbcUrl(jdbcUrl);
    config.setUsername(username);
    config.setPassword(password);

    config.setMaximumPoolSize(2);

    config.setInitializationFailTimeout(0);

    config.setMinimumIdle(0);
    config.setIdleTimeout(META_PG_IDLE_TIMEOUT_MS);
    return new HikariDataSource(config);
  }

  public DataSource metaPgFor(InstanceHandle instance) {
    return metaPgByInstance.computeIfAbsent(instance, k -> metaPgFactory.apply(instance));
  }

  void assignSchedulerPartition(ShellRequest req, String tenantId) {
    try (Connection c = metaPgFor(req.instance()).getConnection();
        PreparedStatement ps = c.prepareStatement(ASSIGN_SCHEDULER_PARTITION_SQL)) {
      ps.setString(1, tenantId);

      int affected = ps.executeUpdate();
      if (log.isDebugEnabled()) {
        log.debug(
            "[hatchet-driver] assign scheduler partition executed: slotId={}, tenantId={},"
                + " affectedRows={}",
            req.slotId(),
            tenantId,
            affected);
      }
    } catch (SQLException | RuntimeException e) {

      log.error(
          "[hatchet-driver] assign scheduler partition failed (engine 1-minute rebalance cron will"
              + " backfill the partition; first-task latency degrades to the 0-60s baseline, acquire"
              + " itself is unaffected): slotId={}, tenantId={}",
          req.slotId(),
          tenantId,
          e);
    }
  }

  @Override
  public void close() {
    for (Map.Entry<InstanceHandle, DataSource> entry : metaPgByInstance.entrySet()) {
      if (entry.getValue() instanceof HikariDataSource hikari) {
        try {
          hikari.close();
        } catch (RuntimeException e) {
          log.warn(
              "[hatchet-driver] close meta PG pool failed, continuing with remaining cleanup:"
                  + " instance={}",
              entry.getKey().name(),
              e);
        }
      }
    }
    metaPgByInstance.clear();
  }
}
