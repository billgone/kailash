/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PgSnapshotManagerTest {

  private final SnapshotStore snapshotStore = mock(SnapshotStore.class);

  private final SchemaDdlSource schemaDdlSource = (instance, schema, serverMajor) -> "-- stub ddl";

  private final PgInstanceConnections connections = new PgInstanceConnections(h -> null, h -> null);

  private final PostgresSlotDriver.SeedConnectionFactory slotConnections =
      req -> mock(Connection.class);

  @Test
  void constructor_nullConnections_throwsNpeNamingConnections() {
    assertThatThrownBy(
            () -> new PgSnapshotManager(null, snapshotStore, schemaDdlSource, slotConnections))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("connections");
  }

  @Test
  void constructor_nullSnapshotStore_throwsNpeNamingSnapshotStore() {
    assertThatThrownBy(
            () -> new PgSnapshotManager(connections, null, schemaDdlSource, slotConnections))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("snapshotStore");
  }

  @Test
  void constructor_nullSchemaDdlSource_throwsNpeNamingSchemaDdlSource() {
    assertThatThrownBy(
            () -> new PgSnapshotManager(connections, snapshotStore, null, slotConnections))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("schemaDdlSource");
  }

  @Test
  void constructor_nullSlotConnections_throwsNpeNamingSlotConnections() {
    assertThatThrownBy(
            () -> new PgSnapshotManager(connections, snapshotStore, schemaDdlSource, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("slotConnections");
  }

  @Test
  void dataLoadTriggerToggleStatements_disable_formAndOrder() {
    assertThat(
            PgSnapshotManager.dataLoadTriggerToggleStatements(
                "kg_ab12cd34", List.of("parent", "child_a", "child_b"), false))
        .containsExactly(
            "ALTER TABLE \"kg_ab12cd34\".\"parent\" DISABLE TRIGGER USER",
            "ALTER TABLE \"kg_ab12cd34\".\"child_a\" DISABLE TRIGGER USER",
            "ALTER TABLE \"kg_ab12cd34\".\"child_b\" DISABLE TRIGGER USER");
  }

  @Test
  void dataLoadTriggerToggleStatements_enable_formAndOrder() {
    assertThat(
            PgSnapshotManager.dataLoadTriggerToggleStatements(
                "kg_ab12cd34", List.of("child_b", "child_a"), true))
        .containsExactly(
            "ALTER TABLE \"kg_ab12cd34\".\"child_b\" ENABLE TRIGGER USER",
            "ALTER TABLE \"kg_ab12cd34\".\"child_a\" ENABLE TRIGGER USER");
  }

  @Test
  void materializedViewRefreshStatements_formAndOrder() {
    assertThat(
            PgSnapshotManager.materializedViewRefreshStatements(
                "kg_ab12cd34", List.of("mv_daily", "mv_monthly")))
        .containsExactly(
            "REFRESH MATERIALIZED VIEW \"kg_ab12cd34\".\"mv_daily\"",
            "REFRESH MATERIALIZED VIEW \"kg_ab12cd34\".\"mv_monthly\"");
  }

  @Test
  void statementBuilders_emptyInput_produceEmptyLists() {
    assertThat(PgSnapshotManager.dataLoadTriggerToggleStatements("kg_ab12cd34", List.of(), false))
        .isEmpty();
    assertThat(PgSnapshotManager.materializedViewRefreshStatements("kg_ab12cd34", List.of()))
        .isEmpty();
  }

  @Test
  void statementBuilders_hostileIdentifier_rejected() {
    assertThatThrownBy(
            () ->
                PgSnapshotManager.dataLoadTriggerToggleStatements(
                    "kg_ab12cd34", List.of("t\"; CREATE ROLE pwn"), false))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class);
    assertThatThrownBy(
            () ->
                PgSnapshotManager.materializedViewRefreshStatements(
                    "kg_ab12cd34", List.of("v\"; DROP ROLE x")))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class);
  }
}
