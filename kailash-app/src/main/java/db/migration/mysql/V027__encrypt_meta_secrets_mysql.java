/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package db.migration.mysql;

import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import com.wxcount.kailash.engine.migration.MetaSecretMigrationSupport;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

@SuppressWarnings("PMD.ClassNamingConventions")
public class V027__encrypt_meta_secrets_mysql extends BaseJavaMigration {

  @Override
  public void migrate(Context context) throws Exception {
    String encodedKey = System.getenv("KAILASH_META_ENCRYPTION_KEY");
    new MetaTextEncryptor(encodedKey);

    try (Statement statement = context.getConnection().createStatement()) {
      statement.execute("ALTER TABLE ka_slot MODIFY credentials_password VARCHAR(1536) NULL");
      statement.execute("ALTER TABLE ka_slot MODIFY credentials_token VARCHAR(6144) NULL");
      statement.execute("ALTER TABLE ka_slot MODIFY spec LONGTEXT NULL");
      statement.execute("ALTER TABLE ka_operation MODIFY payload LONGTEXT NOT NULL");
      statement.execute("ALTER TABLE ka_operation MODIFY result LONGTEXT NULL");
      statement.execute("ALTER TABLE ka_credential_group MODIFY password VARCHAR(1536) NOT NULL");
    }
    migrateSecretsInTransaction(context.getConnection(), encodedKey);
  }

  private static void migrateSecretsInTransaction(Connection connection, String encodedKey)
      throws SQLException {
    boolean autoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      MetaSecretMigrationSupport.migrate(connection, encodedKey);
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(autoCommit);
    }
  }
}
