/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PgSnapshotManagerTest {

  private final SnapshotStore snapshotStore = mock(SnapshotStore.class);

  private final SchemaDdlSource schemaDdlSource =
      (instance, schema, serverMajor, slotRole) -> "-- stub ddl";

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
  void snapshotRejectsSequenceQueryWithoutRow() throws Exception {
    PgInstanceConnections connections = mock(PgInstanceConnections.class);
    var lease = mock(PgInstanceConnections.ConnectionLease.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(connections.leaseInstance(org.mockito.ArgumentMatchers.any())).thenReturn(lease);
    when(lease.jdbc()).thenReturn(jdbc);
    when(jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class))
        .thenReturn(180004);
    when(jdbc.queryForList(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.eq(String.class),
            org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(List.of());
    when(jdbc.queryForList(
            "SELECT sequencename FROM pg_sequences WHERE schemaname = ? ORDER BY sequencename",
            String.class,
            "kg_app"))
        .thenReturn(List.of("seq_app"));
    javax.sql.DataSource dataSource = mock(javax.sql.DataSource.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    Connection connection = mock(Connection.class);
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.getAutoCommit()).thenReturn(true);
    org.postgresql.PGConnection pg = mock(org.postgresql.PGConnection.class);
    when(connection.unwrap(org.postgresql.PGConnection.class)).thenReturn(pg);
    when(pg.getCopyAPI()).thenReturn(mock(org.postgresql.copy.CopyManager.class));
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    java.sql.ResultSet rows = mock(java.sql.ResultSet.class);
    when(statement.executeQuery("SELECT last_value, is_called FROM kg_app.seq_app"))
        .thenReturn(rows);
    when(rows.next()).thenReturn(false);
    PgSnapshotManager manager =
        new PgSnapshotManager(connections, snapshotStore, schemaDdlSource, slotConnections);
    var instance =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "pg-1",
            "postgresql",
            "18",
            "jdbc:postgresql://host:5432/db",
            null,
            null,
            java.util.Map.of());
    ShellRequest request = new ShellRequest("slot-1", "kg_app", "slot_role", null, instance);

    assertThatThrownBy(() -> manager.snapshot(request))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("sequence query returned no row");
  }

  @Test
  void snapshotConnectionCleanupPreservesFirstFailureAndSuppressesSecond() throws Exception {
    Class<?> cleanupType =
        Class.forName(
            "com.wxcount.kailash.plugin.pg.driver.PgSnapshotManager$SnapshotConnectionCleanup");
    var constructor = cleanupType.getDeclaredConstructor(Connection.class, boolean.class);
    constructor.setAccessible(true);
    Connection connection = mock(Connection.class);
    java.sql.SQLException rollback = new java.sql.SQLException("rollback failed");
    java.sql.SQLException autoCommit = new java.sql.SQLException("autoCommit failed");
    org.mockito.Mockito.doThrow(rollback).when(connection).rollback();
    org.mockito.Mockito.doThrow(autoCommit).when(connection).setAutoCommit(true);
    AutoCloseable cleanup = (AutoCloseable) constructor.newInstance(connection, true);

    assertThatThrownBy(cleanup::close)
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasCause(rollback);
    assertThat(rollback.getSuppressed()).containsExactly(autoCommit);
  }

  @Test
  void snapshotConnectionCleanupUsesAutoCommitFailureWhenRollbackSucceeds() throws Exception {
    Class<?> cleanupType =
        Class.forName(
            "com.wxcount.kailash.plugin.pg.driver.PgSnapshotManager$SnapshotConnectionCleanup");
    var constructor = cleanupType.getDeclaredConstructor(Connection.class, boolean.class);
    constructor.setAccessible(true);
    Connection connection = mock(Connection.class);
    java.sql.SQLException autoCommit = new java.sql.SQLException("autoCommit failed");
    org.mockito.Mockito.doThrow(autoCommit).when(connection).setAutoCommit(true);
    AutoCloseable cleanup = (AutoCloseable) constructor.newInstance(connection, true);

    assertThatThrownBy(cleanup::close)
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasCause(autoCommit);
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
