/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package db.migration.sqlite;

import com.wxcount.kailash.engine.migration.MetaSecretMigrationSupport;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

@SuppressWarnings("PMD.ClassNamingConventions")
public class V027__encrypt_meta_secrets_sqlite extends BaseJavaMigration {

  @Override
  public void migrate(Context context) throws Exception {
    MetaSecretMigrationSupport.migrate(
        context.getConnection(), System.getenv("KAILASH_META_ENCRYPTION_KEY"));
  }
}
