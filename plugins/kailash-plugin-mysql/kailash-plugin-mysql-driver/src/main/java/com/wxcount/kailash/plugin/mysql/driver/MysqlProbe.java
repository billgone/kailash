/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
final class MysqlProbe {

  private final InstanceCatalog catalog;

  private final MysqlConnectionRegistry connections;

  private final MysqlSlotLifecycle lifecycle;

  MysqlProbe(
      InstanceCatalog catalog, MysqlConnectionRegistry connections, MysqlSlotLifecycle lifecycle) {
    this.catalog = Objects.requireNonNull(catalog, "catalog");
    this.connections = Objects.requireNonNull(connections, "connections");
    this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
  }

  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    try {
      connections.forProbe(instance).queryForObject("SELECT 1", Integer.class);
      return InstanceHealth.up("SELECT 1 ok");
    } catch (DataAccessException e) {
      log.warn(
          "[mysql-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("SELECT 1 failed: " + e.getMessage());
    }
  }

  private JdbcTemplate probeJdbc(Slot slot) {
    if (slot.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return connections.jdbcFor(
        catalog.require(MysqlSlotDriver.CATEGORY_ID, slot.instance().name()));
  }

  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    try {
      probeJdbc(slot).queryForObject("SELECT 1", Integer.class);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
    } catch (DataAccessException e) {
      log.warn("[mysql-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "DOWN", Instant.now());
    }
  }

  public ProbeResult.StatsProbe probeStats(Slot slot) {
    String database = lifecycle.lookupDatabase(slot);
    JdbcTemplate jdbc = probeJdbc(slot);
    try {
      AtomicReference<long[]> stats = new AtomicReference<>(new long[2]);
      jdbc.query(
          "SELECT COUNT(*), COALESCE(SUM(TABLE_ROWS), 0) FROM information_schema.tables"
              + " WHERE table_schema = ?",
          rs -> {
            stats.set(new long[] {rs.getLong(1), rs.getLong(2)});
          },
          database);
      long[] pair = stats.get();
      return new ProbeResult.StatsProbe(
          slot.slotId(), pair[0], String.valueOf(pair[1]), Map.of("database", database));
    } catch (DataAccessException e) {
      log.warn("[mysql-driver] probeStats failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }
}
