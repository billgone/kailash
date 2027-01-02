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
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class V033MigrationTest {

  @TempDir Path tmp;

  @Test
  void sqliteMigrationAddsPersistentPrewarmCompletionMarker() throws Exception {
    String url = "jdbc:sqlite:" + tmp.resolve("v033.db");
    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();
    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      try (ResultSet rows = statement.executeQuery("PRAGMA table_info('ka_instance')")) {
        boolean found = false;
        while (rows.next()) {
          if ("pool_prewarm_completed".equals(rows.getString("name"))) {
            assertThat(rows.getString("type")).isEqualTo("BOOLEAN");
            assertThat(rows.getInt("notnull")).isEqualTo(1);
            assertThat(rows.getString("dflt_value")).isEqualTo("0");
            found = true;
          }
        }
        assertThat(found).isTrue();
      }
      statement.executeUpdate(
          "INSERT INTO ka_instance (id,category,name,agent_id,endpoint,capacity,healthy,registered_at)"
              + " VALUES (1,'postgresql','pg-1','agent-1','jdbc:postgresql://host:5432/db',1,1,"
              + "CURRENT_TIMESTAMP)");
      try (ResultSet rows =
          statement.executeQuery("SELECT pool_prewarm_completed FROM ka_instance WHERE id=1")) {
        assertThat(rows.next()).isTrue();
        assertThat(rows.getBoolean(1)).isFalse();
      }
    }
  }
}
