/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.Slot;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
public final class PgProbe {

  static final String SQL_PING = "SELECT 1";

  static final String SQL_TABLE_COUNT =
      "SELECT count(*) FROM information_schema.tables WHERE table_schema = ?";

  static final String SQL_TOTAL_ROWS =
      "SELECT COALESCE(SUM(n_live_tup),0)::bigint FROM pg_stat_user_tables WHERE schemaname = ?";

  private PgProbe() {}

  public static ProbeResult.HealthProbe health(JdbcTemplate jdbc, Slot slot) {
    String schema = slot.resourceName();
    try {

      jdbc.queryForObject(SQL_PING, Integer.class);

      Integer tableCount = jdbc.queryForObject(SQL_TABLE_COUNT, Integer.class, schema);
      int tables = tableCount == null ? 0 : tableCount;
      String color = tables > 0 ? "green" : "yellow";
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), color, Instant.now());
    } catch (DataAccessException e) {
      log.warn("[pg-probe] health failed, slotId={}, schema={}", slot.slotId(), schema, e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "red", Instant.now());
    }
  }

  public static ProbeResult.StatsProbe stats(JdbcTemplate jdbc, Slot slot) {
    String schema = slot.resourceName();
    Integer tableCount = jdbc.queryForObject(SQL_TABLE_COUNT, Integer.class, schema);
    Long totalRows = jdbc.queryForObject(SQL_TOTAL_ROWS, Long.class, schema);

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<String, Object> extra = new HashMap<>();
    extra.put("schema", schema);
    Integer tableCountOrZero;
    if (tableCount == null) {
      tableCountOrZero = 0;
    } else {
      tableCountOrZero = tableCount;
    }
    extra.put("tableCount", tableCountOrZero);
    Long totalRowsOrZero;
    if (totalRows == null) {
      totalRowsOrZero = 0L;
    } else {
      totalRowsOrZero = totalRows;
    }
    extra.put("totalRows", totalRowsOrZero);
    return new ProbeResult.StatsProbe(slot.slotId(), totalRowsOrZero, "0b", extra);
  }

  public static ProbeResult.LogsProbe logs(String slotId, int page, int size, String query) {
    return new ProbeResult.LogsProbe(slotId, page, size, 0L, List.of());
  }
}
