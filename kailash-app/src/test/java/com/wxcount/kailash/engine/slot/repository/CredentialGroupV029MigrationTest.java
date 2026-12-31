/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialGroupV029MigrationTest {

  @TempDir Path tmp;

  @Test
  void freshSchema_hasNullableMembershipColumnsIndexAndRestrictForeignKey() throws Exception {
    String url = "jdbc:sqlite:" + tmp.resolve("fresh.db");
    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();

    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      assertThat(column(statement, "ka_credential_group", "state"))
          .containsEntry("type", "VARCHAR(16)")
          .containsEntry("notnull", 1)
          .containsEntry("dflt_value", "'PENDING'");
      assertThat(column(statement, "ka_slot", "credential_group_id"))
          .containsEntry("type", "BIGINT")
          .containsEntry("notnull", 0);
      assertThat(column(statement, "ka_slot", "credential_group_left_at"))
          .containsEntry("notnull", 0);
      assertThat(columnNames(statement, "ka_credential_group")).doesNotContain("slot_count");

      List<String> groupIndexes = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery("PRAGMA index_list(ka_slot)")) {
        while (rows.next()) {
          if ("idx_ka_slot_credential_group_id".equals(rows.getString("name"))) {
            groupIndexes.add(rows.getString("name"));
          }
        }
      }
      assertThat(groupIndexes).containsExactly("idx_ka_slot_credential_group_id");
      try (ResultSet columns =
          statement.executeQuery("PRAGMA index_info(idx_ka_slot_credential_group_id)")) {
        assertThat(columns.next()).isTrue();
        assertThat(columns.getString("name")).isEqualTo("credential_group_id");
        assertThat(columns.next()).isFalse();
      }

      try (ResultSet rows = statement.executeQuery("PRAGMA foreign_key_list(ka_slot)")) {
        assertThat(rows.next()).isTrue();
        assertThat(rows.getString("table")).isEqualTo("ka_credential_group");
        assertThat(rows.getString("from")).isEqualTo("credential_group_id");
        assertThat(rows.getString("to")).isEqualTo("id");
        assertThat(rows.getString("on_delete")).isEqualTo("RESTRICT");
        assertThat(rows.next()).isFalse();
      }
    }
  }

  @Test
  void upgradeFromV028_preservesLegacyRowsAndDefaultsStateToPending() throws Exception {
    String url = "jdbc:sqlite:" + tmp.resolve("upgrade.db");
    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .target("28")
        .load()
        .migrate();

    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      statement.executeUpdate(
          "INSERT INTO ka_credential_group"
              + " (category, instance_name, username, password, slot_count)"
              + " VALUES ('pg', 'pg-1', 'legacy-group', 'pw', 4)");
    }

    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();

    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "SELECT state FROM ka_credential_group WHERE username = 'legacy-group'")) {
      assertThat(rows.next()).isTrue();
      assertThat(rows.getString("state")).isEqualTo("PENDING");
      assertThat(columnNames(statement, "ka_credential_group")).doesNotContain("slot_count");
    }
  }

  private static List<String> columnNames(Statement statement, String table) throws Exception {
    List<String> names = new ArrayList<>();
    try (ResultSet rows = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
      while (rows.next()) {
        names.add(rows.getString("name"));
      }
    }
    return names;
  }

  private static Map<String, Object> column(Statement statement, String table, String name)
      throws Exception {
    try (ResultSet rows = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
      while (rows.next()) {
        if (name.equals(rows.getString("name"))) {
          Map<String, Object> column = new LinkedHashMap<>();
          column.put("type", rows.getString("type"));
          column.put("notnull", rows.getInt("notnull"));
          column.put("dflt_value", rows.getString("dflt_value"));
          return column;
        }
      }
    }
    throw new AssertionError("Missing column " + table + "." + name);
  }
}
