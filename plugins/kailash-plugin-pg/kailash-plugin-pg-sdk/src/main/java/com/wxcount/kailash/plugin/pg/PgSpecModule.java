/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.GaugeFieldDoc;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import java.util.Map;

/**
 * PG plugin DTO registration (ServiceLoader).
 *
 * <p>The translation overrides delegate to {@link PgSpecTranslator} - the suffix whitelist check is
 * moved forward to the translation step: an illegal suffix fails fast at the engine and never
 * reaches the driver, let alone the instance.
 */
public class PgSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return PgSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return PgConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((PgConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return PgSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return PgSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return PgSpecTranslator.toShellSpec((PgSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return PgSpecTranslator.toSeedPayload((PgSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return PgSpecTranslator.toSeedPayload((PgSeedSpec) requestSeed);
  }

  /**
   * Gauge keys the pg driver fills into {@code InstanceHealth#gauges} during instance probing. Both
   * readings come from the probe's admin connection: {@code connections} is the pg_stat_activity
   * row count within the admin credential's visibility scope (superuser = all; the probe connection
   * itself counts), {@code connections_limit} is the instance's SHOW max_connections value.
   */
  @Override
  public List<GaugeFieldDoc> gaugeFields() {
    return List.of(
        new GaugeFieldDoc(
            "connections",
            "pg_stat_activity connection count within the admin credential's visibility scope "
                + "(superuser = all; the probe connection itself counts)"),
        new GaugeFieldDoc("connections_limit", "the instance's SHOW max_connections value"));
  }

  @Override
  public String description() {
    return "A PostgreSQL database schema with its own role. Use when you need an isolated PG schema "
        + "for integration tests or experiments - one slot = a dedicated schema on a shared PG instance "
        + "+ a dedicated credential pair. An optional empty resource pool can hand out prebuilt "
        + "schemas and roles when the engine, agent and client switches allow it; pooled release "
        + "synchronously revokes access before the resource is asynchronously dropped and rebuilt.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "postgresql", "schemaSuffix": "mytest", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme/host/port/database, searchPath = your schema, parameters = the instance's own query params), urls = ready-made connection strings - plain keys (jdbc/libpq/sqlalchemyPsycopg2/sqlalchemyPsycopg) carry no credentials, the Auth keys (jdbcAuth/libpqAuth) carry them; resourceName = the schema name (kg_<8hex>_mytest), credentials.username/password = the dedicated account.
        Usage: pick the urls key matching your client and pass credentials separately for the plain keys - every URL already pins search_path to your schema (options=-c search_path=<schema>,public), so unqualified SQL lands there; the SQLAlchemy keys are for psycopg2/psycopg only (the asyncpg dialect rejects URL options - use libpqAuth, or set search_path from connection.searchPath yourself), and jdbcAuth puts user/password in the query (pgjdbc ignores URL userinfo).
        Notes: schemaSuffix is required; precreateResource omitted/true creates the schema (explicit false -> 400); pass createSchemaPrivilege: true to also get schema-create privilege (not granted by default); seed can carry create-table SQL, executed inside the schema on provision; restore_snapshot is a data-level rollback of the slot's own snapshot - tables created after the snapshot are kept, and a snapshotted table ALTERed afterwards fails the restore on column mismatch (release + re-acquire for a clean slate).""";
  }
}
