/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/** DTO registration for the MySQL plugin. */
public class MysqlSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return MysqlSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return MysqlConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((MysqlConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return MysqlSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return MysqlSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return MysqlSpecTranslator.toShellSpec((MysqlSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return MysqlSpecTranslator.toSeedPayload((MysqlSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return MysqlSpecTranslator.toSeedPayload((MysqlSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A MySQL database. Use when you need an isolated MySQL database with its own account for "
        + "integration tests or dialect verification - one slot = one dedicated database + a GRANT ALL "
        + "credential pair; version routing supported (8.4/9.x dual-version instances).";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "mysql", "databaseName": "mydb", "version": "8.4", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme/host/port, database = your database), urls = ready-made connection strings - plain keys (jdbc/mysql/sqlalchemyPymysql/sqlalchemyMysqldb/sqlalchemyMysqlconnector) carry no credentials, jdbcAuth/mysqlAuth carry them in the URL userinfo; resourceName = the database name (kg-<8hex>-mydb), credentials.username/password = the dedicated account (GRANT ALL).
        Usage: pick the urls key matching your client and pass credentials separately for the plain keys - every key already ends at your database; Go's database/sql driver rejects mysql:// URLs - build the DSN from connection.host/port/database instead.
        Notes: databaseName optional (empty = purely random name); version optional (empty = the plugin's default version; see describe_category's supportedVersions for legal values); explicit precreateResource false -> 400; createSchemaPrivilege: true grants wildcard create-database privilege (not granted by default); seed can carry create-table SQL.""";
  }
}
