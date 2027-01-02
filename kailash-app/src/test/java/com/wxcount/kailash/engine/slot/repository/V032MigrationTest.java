/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class V032MigrationTest {

  @TempDir Path tmp;

  @Test
  void sqliteMigrationCreatesPoolResourceAndSlotColumns() throws Exception {
    String url = "jdbc:sqlite:" + tmp.resolve("v032.db");
    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();
    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      Map<String, ColumnMeta> columns = columns(statement, "ka_pg_pool_resource");
      assertThat(columns).containsExactlyInAnyOrderEntriesOf(expectedSqliteColumns());
      assertThat(columns.keySet()).hasSize(29);

      Map<String, ColumnMeta> slotColumns = columns(statement, "ka_slot");
      assertThat(slotColumns.get("pool_resource_id"))
          .isEqualTo(new ColumnMeta("VARCHAR(64)", true, null));
      assertThat(slotColumns.get("pool_resource_generation"))
          .isEqualTo(new ColumnMeta("BIGINT", true, null));
      assertThat(slotColumns.get("pool_prepare_endpoint"))
          .isEqualTo(new ColumnMeta("VARCHAR(1024)", true, null));
      assertThat(slotColumns.get("pool_prepare_pool_endpoint"))
          .isEqualTo(new ColumnMeta("VARCHAR(1024)", true, null));

      Map<String, List<String>> indexes = indexes(statement);
      assertThat(indexes)
          .containsEntry(
              "idx_ka_pg_pool_resource_claim",
              List.of("instance_name", "schema_suffix", "create_schema_privilege", "state", "id"))
          .containsEntry(
              "idx_ka_pg_pool_resource_worker",
              List.of("state", "next_retry_at", "attempt_started_at"))
          .containsEntry("idx_ka_pg_pool_resource_capacity", List.of("instance_name", "state"));
      assertThat(uniqueConstraintColumns(statement))
          .containsExactlyInAnyOrderElementsOf(expectedUniqueConstraints());

      insertResource(statement, "r1", "s1", "role1", "ns1", "nrole1");
      assertRejected(
          statement, insertSql("r2", "s1", "role2", "ns2", "nrole2"), "instance_name, schema_name");
      assertRejected(
          statement, insertSql("r3", "s3", "role1", "ns3", "nrole3"), "instance_name, role_name");
      assertRejected(
          statement,
          insertSql("r4", "s4", "role4", "ns1", "nrole4"),
          "instance_name, next_schema_name");
      assertRejected(
          statement,
          insertSql("r5", "s5", "role5", "ns5", "nrole1"),
          "instance_name, next_role_name");
    }
  }

  private static Map<String, ColumnMeta> expectedSqliteColumns() {
    Map<String, ColumnMeta> expected = new LinkedHashMap<>();
    expected.put("id", new ColumnMeta("VARCHAR(64)", false, null));
    expected.put("instance_name", new ColumnMeta("VARCHAR(64)", false, null));
    expected.put("schema_suffix", new ColumnMeta("VARCHAR(64)", false, null));
    expected.put("create_schema_privilege", new ColumnMeta("BOOLEAN", false, "FALSE"));
    expected.put("state", new ColumnMeta("VARCHAR(16)", false, null));
    expected.put("generation", new ColumnMeta("BIGINT", false, "0"));
    expected.put("schema_name", new ColumnMeta("VARCHAR(63)", true, null));
    expected.put("role_name", new ColumnMeta("VARCHAR(63)", true, null));
    expected.put("password", new ColumnMeta("VARCHAR(1536)", true, null));
    expected.put("connection_json", new ColumnMeta("TEXT", true, null));
    expected.put("prepare_endpoint", new ColumnMeta("VARCHAR(1024)", true, null));
    expected.put("prepare_pool_endpoint", new ColumnMeta("VARCHAR(1024)", true, null));
    expected.put("next_schema_name", new ColumnMeta("VARCHAR(63)", true, null));
    expected.put("next_role_name", new ColumnMeta("VARCHAR(63)", true, null));
    expected.put("next_password", new ColumnMeta("VARCHAR(1536)", true, null));
    expected.put("current_attempt", new ColumnMeta("INTEGER", false, "0"));
    expected.put("disable_pending", new ColumnMeta("BOOLEAN", false, "FALSE"));
    expected.put("attempt_started_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("next_retry_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("last_error", new ColumnMeta("TEXT", true, null));
    expected.put("error_since", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("consecutive_failures", new ColumnMeta("INTEGER", false, "0"));
    expected.put("unrecoverable_notified", new ColumnMeta("BOOLEAN", false, "FALSE"));
    expected.put("released_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("discarded_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("cleanup_confirmed_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("last_used_at", new ColumnMeta("TIMESTAMP", true, null));
    expected.put("created_at", new ColumnMeta("TIMESTAMP", false, null));
    expected.put("updated_at", new ColumnMeta("TIMESTAMP", false, null));
    return expected;
  }

  private static List<List<String>> expectedUniqueConstraints() {
    return List.of(
        List.of("instance_name", "schema_name"),
        List.of("instance_name", "role_name"),
        List.of("instance_name", "next_schema_name"),
        List.of("instance_name", "next_role_name"));
  }

  private static Map<String, ColumnMeta> columns(Statement statement, String table)
      throws SQLException {
    Map<String, ColumnMeta> columns = new LinkedHashMap<>();
    try (ResultSet rows = statement.executeQuery("PRAGMA table_info('" + table + "')")) {
      while (rows.next()) {
        columns.put(
            rows.getString("name"),
            new ColumnMeta(
                rows.getString("type"), rows.getInt("notnull") == 0, rows.getString("dflt_value")));
      }
    }
    return columns;
  }

  private static Map<String, List<String>> indexes(Statement statement) throws SQLException {
    List<String> names = new ArrayList<>();
    try (ResultSet rows = statement.executeQuery("PRAGMA index_list('ka_pg_pool_resource')")) {
      while (rows.next()) {
        String name = rows.getString("name");
        if (name.startsWith("idx_")) {
          names.add(name);
        }
      }
    }
    Map<String, List<String>> indexes = new LinkedHashMap<>();
    for (String name : names) {
      indexes.put(name, indexColumns(statement, name));
    }
    return indexes;
  }

  private static Set<List<String>> uniqueConstraintColumns(Statement statement)
      throws SQLException {
    List<String> names = new ArrayList<>();
    try (ResultSet rows = statement.executeQuery("PRAGMA index_list('ka_pg_pool_resource')")) {
      while (rows.next()) {
        if ("u".equals(rows.getString("origin"))) {
          names.add(rows.getString("name"));
        }
      }
    }
    Set<List<String>> constraints = new LinkedHashSet<>();
    for (String name : names) {
      constraints.add(indexColumns(statement, name));
    }
    return constraints;
  }

  private static List<String> indexColumns(Statement statement, String indexName)
      throws SQLException {
    List<String> columns = new ArrayList<>();
    try (ResultSet rows = statement.executeQuery("PRAGMA index_info('" + indexName + "')")) {
      while (rows.next()) {
        columns.add(rows.getString("name"));
      }
    }
    return columns;
  }

  private static void insertResource(
      Statement statement,
      String id,
      String schema,
      String role,
      String nextSchema,
      String nextRole)
      throws SQLException {
    statement.executeUpdate(insertSql(id, schema, role, nextSchema, nextRole));
  }

  private static String insertSql(
      String id, String schema, String role, String nextSchema, String nextRole) {
    return "INSERT INTO ka_pg_pool_resource"
        + " (id,instance_name,schema_suffix,create_schema_privilege,state,generation,"
        + "schema_name,role_name,next_schema_name,next_role_name,current_attempt,created_at,updated_at)"
        + " VALUES ('"
        + id
        + "','shared','app',0,'READY',0,'"
        + schema
        + "','"
        + role
        + "','"
        + nextSchema
        + "','"
        + nextRole
        + "',0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)";
  }

  private static void assertRejected(Statement statement, String sql, String columns) {
    Throwable failure =
        org.assertj.core.api.Assertions.catchThrowable(() -> statement.executeUpdate(sql));
    assertThat(failure)
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("UNIQUE constraint failed");
    for (String column : columns.split(",")) {
      assertThat(failure).hasMessageContaining(column.trim());
    }
  }

  private record ColumnMeta(String type, boolean nullable, String defaultValue) {}
}
