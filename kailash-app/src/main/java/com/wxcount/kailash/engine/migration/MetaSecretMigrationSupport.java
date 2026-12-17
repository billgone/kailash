/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.migration;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@SuppressFBWarnings(
    value = {
      "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      "SQL_PREPARED_STATEMENT_GENERATED_FROM_NONCONSTANT_STRING"
    },
    justification =
        "SQL identifiers come only from the private fixed six-column allowlist; values are bound parameters")
public final class MetaSecretMigrationSupport {

  private static final int BATCH_SIZE = 500;
  private static final String PREFIX = "v1:";

  private static final SecretColumn[] SECRET_COLUMNS = {
    new SecretColumn("ka_slot", "id", "credentials_password"),
    new SecretColumn("ka_slot", "id", "credentials_token"),
    new SecretColumn("ka_slot", "id", "spec"),
    new SecretColumn("ka_operation", "id", "payload"),
    new SecretColumn("ka_operation", "id", "result"),
    new SecretColumn("ka_credential_group", "id", "password")
  };

  private MetaSecretMigrationSupport() {}

  public static void migrate(Connection connection, String encodedKey) throws SQLException {
    MetaTextEncryptor encryptor = new MetaTextEncryptor(encodedKey);
    for (SecretColumn column : SECRET_COLUMNS) {
      migrateColumn(connection, encryptor, column);
    }
    verifyNoPlaintext(connection, encryptor);
  }

  public static void verifyNoPlaintext(Connection connection) throws SQLException {
    verifyNoPlaintext(connection, MetaTextEncryptor.fromEnvironment());
  }

  private static void verifyNoPlaintext(Connection connection, MetaTextEncryptor encryptor)
      throws SQLException {
    for (SecretColumn column : SECRET_COLUMNS) {
      String sql = "SELECT " + column.column() + " FROM " + column.table();
      try (Statement statement = connection.createStatement();
          ResultSet rows = statement.executeQuery(sql)) {
        while (rows.next()) {
          String value = rows.getString(1);
          if (value == null) {
            continue;
          }
          if (!value.startsWith(PREFIX)) {
            throw new InternalErrorException(
                SystemErrorCode.ILLEGAL_STATE,
                "V027 residual plaintext in " + column.table() + "." + column.column());
          }
          try {
            encryptor.decrypt(value);
          } catch (RuntimeException e) {
            throw new InternalErrorException(
                SystemErrorCode.ILLEGAL_STATE,
                "V027 encrypted value validation failed in "
                    + column.table()
                    + "."
                    + column.column(),
                e);
          }
        }
      }
    }
  }

  private static void migrateColumn(
      Connection connection, MetaTextEncryptor encryptor, SecretColumn column) throws SQLException {
    String selectSql =
        "SELECT "
            + column.key()
            + ", "
            + column.column()
            + " FROM "
            + column.table()
            + " WHERE "
            + column.column()
            + " IS NOT NULL";
    String updateSql =
        "UPDATE " + column.table() + " SET " + column.column() + "=? WHERE " + column.key() + "=?";
    boolean firstBatch = true;
    String lastKey = null;
    while (true) {
      String batchSql =
          firstBatch
              ? selectSql + " ORDER BY " + column.key() + " LIMIT " + BATCH_SIZE
              : selectSql
                  + " AND "
                  + column.key()
                  + ">? ORDER BY "
                  + column.key()
                  + " LIMIT "
                  + BATCH_SIZE;
      try (PreparedStatement select = connection.prepareStatement(batchSql)) {
        if (!firstBatch) {
          select.setString(1, lastKey);
        }
        try (ResultSet rows = select.executeQuery();
            PreparedStatement update = connection.prepareStatement(updateSql)) {
          int count = 0;
          String batchLastKey = null;
          while (rows.next()) {
            String key = rows.getString(1);
            String value = rows.getString(2);
            batchLastKey = key;
            if (value.startsWith(PREFIX)) {

              encryptor.decrypt(value);
              count++;
              continue;
            }
            update.setString(1, encryptor.encrypt(value));
            update.setString(2, key);
            update.executeUpdate();
            count++;
          }
          if (count < BATCH_SIZE) {
            return;
          }
          lastKey = batchLastKey;
          firstBatch = false;
        }
      }
    }
  }

  private record SecretColumn(String table, String key, String column) {}
}
