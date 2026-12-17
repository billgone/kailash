/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.plugin.pg.driver.PgProbe;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PgProbeTest {

  private JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
  }

  @Test
  void health_returnsGreenWhenSelect1WorksAndSchemaHasTables() {
    when(jdbc.queryForObject(eq("SELECT 1"), eq(Integer.class))).thenReturn(1);
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(2);

    ProbeResult.HealthProbe hp = PgProbe.health(jdbc, newSlot("s-h1", "tenant_h1"));

    assertThat(hp.slotId()).isEqualTo("s-h1");
    assertThat(hp.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(hp.healthDetail()).isEqualTo("green");
    assertThat(hp.probedAt()).isNotNull();
  }

  @Test
  void health_returnsRedOnException() {
    when(jdbc.queryForObject(eq("SELECT 1"), eq(Integer.class)))
        .thenThrow(new DataAccessException("connection refused") {});

    ProbeResult.HealthProbe hp = PgProbe.health(jdbc, newSlot("s-h2", "tenant_h2"));

    assertThat(hp.healthDetail()).isEqualTo("red");
    assertThat(hp.slotId()).isEqualTo("s-h2");
  }

  @Test
  void health_schemaConnected_returnsYellowWhenNoTables() {
    when(jdbc.queryForObject(eq("SELECT 1"), eq(Integer.class))).thenReturn(1);
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(0);

    ProbeResult.HealthProbe hp = PgProbe.health(jdbc, newSlot("s-h3", "tenant_h3"));

    assertThat(hp.healthDetail()).isEqualTo("yellow");
  }

  @Test
  void stats_returnsTableCount() {
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(2);
    when(jdbc.queryForObject(anyString(), eq(Long.class), any())).thenReturn(42L);

    ProbeResult.StatsProbe sp = PgProbe.stats(jdbc, newSlot("s-s1", "tenant_s1"));

    assertThat(sp.slotId()).isEqualTo("s-s1");
    assertThat(sp.docCount()).isEqualTo(42L);
    assertThat(sp.sizeBytes()).isEqualTo("0b");
    assertThat(sp.extra()).containsEntry("tableCount", 2).containsEntry("schema", "tenant_s1");
  }

  @Test
  void stats_handlesNullSumsAsZero() {
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(0);
    when(jdbc.queryForObject(anyString(), eq(Long.class), any())).thenReturn(null);

    ProbeResult.StatsProbe sp = PgProbe.stats(jdbc, newSlot("s-s2", "tenant_s2"));

    assertThat(sp.docCount()).isEqualTo(0L);
  }

  @Test
  void stats_handlesNullTableCountAsZero() {
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(null);
    when(jdbc.queryForObject(anyString(), eq(Long.class), any())).thenReturn(7L);

    ProbeResult.StatsProbe sp = PgProbe.stats(jdbc, newSlot("s-s3", "tenant_s3"));

    assertThat(sp.docCount()).isEqualTo(7L);
    assertThat(sp.extra()).containsEntry("tableCount", 0);
  }

  @Test
  void logs_returnsEmptyList() {
    ProbeResult.LogsProbe lp = PgProbe.logs("s-l1", 0, 20, "ERROR");

    assertThat(lp.slotId()).isEqualTo("s-l1");
    assertThat(lp.page()).isEqualTo(0);
    assertThat(lp.size()).isEqualTo(20);
    assertThat(lp.total()).isEqualTo(0);
    assertThat(lp.entries()).isEqualTo(List.of());
  }

  private Slot newSlot(String id, String resourceName) {
    return new Slot(
        id,
        "postgresql",
        resourceName,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        null);
  }
}
