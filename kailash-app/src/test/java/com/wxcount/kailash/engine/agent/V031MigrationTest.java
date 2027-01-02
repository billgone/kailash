/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class V031MigrationTest {

  @TempDir Path tmp;

  @Test
  void sqliteMigrationAddsAllColumns() throws Exception {
    String url = "jdbc:sqlite:" + tmp.resolve("v031.db");
    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();
    try (Connection connection = DriverManager.getConnection(url);
        Statement statement = connection.createStatement()) {
      assertThat(columns(statement, "ka_instance"))
          .contains(
              "capabilities",
              "pool_capacity",
              "pool_warmup",
              "pool_endpoint",
              "pg_pool_size",
              "pg_worker_pool_size");
      assertThat(columns(statement, "ka_agent"))
          .contains("pool_empty_enabled", "pool_initialized_enabled");
    }
  }

  private static Set<String> columns(Statement statement, String table) throws Exception {
    Set<String> names = new HashSet<>();
    try (ResultSet rows = statement.executeQuery("SELECT * FROM " + table + " LIMIT 0")) {
      for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) {
        names.add(rows.getMetaData().getColumnName(i));
      }
    }
    return names;
  }
}
