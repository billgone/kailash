/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialGroupV028UpgradeTest {

  @TempDir Path tmp;

  private static Flyway flywayTo(String url, String target) {
    return Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .target(target)
        .load();
  }

  @Test
  void v026Upgrade_preservesLegacyRowsAndEnablesFourDimensionKey() throws Exception {
    Path db = tmp.resolve("v025.db");
    String url = "jdbc:sqlite:" + db;

    flywayTo(url, "25").migrate();

    try (Connection c = DriverManager.getConnection(url);
        PreparedStatement ps =
            c.prepareStatement(
                "INSERT INTO ka_credential_group (category, instance_name, username, password,"
                    + " slot_count, group_hex) VALUES (?,?,?,?,?,?)")) {
      ps.setString(1, "elasticsearch");
      ps.setString(2, "es-1");
      ps.setString(3, "legacy-group");
      ps.setString(4, "legacy-secret");
      ps.setInt(5, 2);
      ps.setString(6, "abcd1234");
      ps.executeUpdate();
    }

    Flyway.configure()
        .dataSource(url, null, null)
        .locations("classpath:db/migration/sqlite")
        .load()
        .migrate();

    try (Connection c = DriverManager.getConnection(url);
        Statement st = c.createStatement();
        ResultSet rs =
            st.executeQuery(
                "SELECT category, instance_name, tenant_id, username, password, slot_count,"
                    + " group_hex FROM ka_credential_group WHERE username='legacy-group'")) {
      assertThat(rs.next()).as("存量行在 V028 表重建后保留").isTrue();
      assertThat(rs.getString("category")).isEqualTo("elasticsearch");
      assertThat(rs.getString("instance_name")).isEqualTo("es-1");
      assertThat(rs.getObject("tenant_id")).as("存量行 tenant_id 置 NULL（ROOT/平台口径）").isNull();

      String encryptedPassword = rs.getString("password");
      assertThat(encryptedPassword).startsWith("v1:").isNotEqualTo("legacy-secret");
      assertThat(MetaTextEncryptor.fromEnvironment().decrypt(encryptedPassword))
          .isEqualTo("legacy-secret");
      assertThat(rs.getInt("slot_count")).isEqualTo(2);
      assertThat(rs.getString("group_hex")).as("V010 的 group_hex 在表重建后保留").isEqualTo("abcd1234");
    }

    try (Connection c = DriverManager.getConnection(url)) {

      try (PreparedStatement first =
              c.prepareStatement(
                  "INSERT INTO ka_credential_group (category, instance_name, tenant_id, username,"
                      + " password, slot_count) VALUES ('elasticsearch','es-1','tenant-a',"
                      + " 'legacy-group','x',0)");
          PreparedStatement dup =
              c.prepareStatement(
                  "INSERT INTO ka_credential_group (category, instance_name, tenant_id, username,"
                      + " password, slot_count) VALUES ('elasticsearch','es-1','tenant-a',"
                      + " 'legacy-group','y',0)")) {
        first.executeUpdate();
        assertThatThrownBy(dup::executeUpdate)
            .as("同 (category, instance, tenant, username) 重复必须被新唯一索引拒绝")
            .isInstanceOf(SQLException.class);
      }

      try (PreparedStatement platform =
          c.prepareStatement(
              "INSERT INTO ka_credential_group (category, instance_name, tenant_id, username,"
                  + " password, slot_count) VALUES ('elasticsearch','es-1',NULL,'legacy-group',"
                  + " 'platform-pass',0)")) {
        platform.executeUpdate();
      }
    }
  }
}
