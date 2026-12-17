/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;

/**
 * MySQL slot spec (category="mysql").
 *
 * <p>A class with fields instead of a record: a record cannot extend the abstract base class {@link
 * SlotSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern, and this class's record-style accessors
 * ({@code databaseName()} and the like, without the get prefix) are not automatically recognized as
 * properties on a plain class, so {@link JsonProperty} is declared explicitly to pin the property
 * names (both serialization and deserialization rely on this annotation, aligned with the pg/minio
 * plugins' manual contract style).
 *
 * <p><b>databaseName nullability semantics</b> (aligned with the minio {@code MinioSlotSpec} suffix
 * pattern):
 *
 * <ul>
 *   <li>{@code null}/empty = the driver derives a purely random name {@code kg-<8hex>} ({@code
 *       SlotNameDeriver})
 *   <li>When provided, it must pass {@code MysqlIdentifierValidator.validateSuffix} (the suffix
 *       whitelist, validated on the driver side — Bean Validation cannot express the "validate only
 *       if non-null" predicate constraint, and this keeps the validation rule cohesive in a single
 *       validator)
 * </ul>
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: when
 * nested inside acquire, the parent spec is already a concrete type, so deserialization needs no
 * {@code category} discriminator field (the acquire form {@code "seed": { "seedSql": [...] }}
 * carries no category). {@code defaultImpl=MysqlSeedSpec.class} ensures a payload without {@code
 * category} falls back to this class; with {@code category}, dispatch goes by subtype.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("mysql")
public class MysqlSlotSpec extends SlotSpec {
  /**
   * Database name suffix (nullable — null/empty = the driver derives a purely random
   * kg-&lt;8hex&gt; name; when provided it must pass {@code
   * MysqlIdentifierValidator.validateSuffix}).
   */
  @Schema(
      description =
          "Optional database name suffix (null/empty = driver derives a purely random kg-<8hex> "
              + "name); validated by the driver's identifier validator when provided.")
  private final String databaseName;

  /** Initialization seed (executed inside the database at provision; nullable). */
  @Schema(description = "Optional seed: SQL statements executed inside the database at provision.")
  @Valid
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = MysqlSeedSpec.class)
  @JsonSubTypes(@Type(value = MysqlSeedSpec.class, name = "mysql"))
  private final MysqlSeedSpec seed;

  /**
   * Explicitly requests database-level self-management privilege (nullable tri-state: null/false =
   * not granted, true = granted).
   *
   * <p>MySQL's {@code CREATE DATABASE} checks the CREATE privilege on the database name being
   * created — the IT self-managed database setup (scenarios such as {@code kg_<hex>_selfmade})
   * requires the slot user to be able to create databases <b>and use them</b> (create tables / load
   * data), so when explicitly requested the driver grants {@code GRANT ALL PRIVILEGES ON `kg-<slot
   * hex>%`.* TO <user>} (GRANT CREATE alone only allows creating the database, not creating tables
   * inside it — verified experimentally). MySQL supports wildcard GRANT on database names
   * (backtick-quoted, {@code %} matching any sequence), narrower in scope than PG's whole-database
   * CREATE — isomorphic to es's same-prefix wildcard. Not granted by default (least privilege).
   *
   * <p>Credential group semantics: the user is shared at group level, and a request from any slot
   * in the group grants it (idempotent GRANT — re-granting raises no error); on deprovision it
   * disappears with DROP USER, so no revocation is needed.
   */
  @Schema(
      description =
          "Tri-state: true grants wildcard ALL privileges on kg-<hex>%.* so the slot user can "
              + "self-create and use databases; default not granted (least privilege).")
  private final Boolean createSchemaPrivilege;

  public MysqlSlotSpec(
      @JsonProperty("databaseName") String databaseName,
      @JsonProperty("seed") MysqlSeedSpec seed,
      @JsonProperty("createSchemaPrivilege") Boolean createSchemaPrivilege) {
    this.databaseName = databaseName;
    this.seed = seed == null ? new MysqlSeedSpec(List.of()) : seed;
    this.createSchemaPrivilege = createSchemaPrivilege;
  }

  /**
   * Two-argument convenience constructor (does not request createSchemaPrivilege — equivalent to
   * passing null as the third argument).
   *
   * <p>For Java consumers' convenience only; it does not participate in JSON deserialization (no
   * {@link JsonProperty} annotation — Jackson uses the three-argument properties creator and
   * ignores this overload, so no creator ambiguity arises).
   */
  public MysqlSlotSpec(String databaseName, MysqlSeedSpec seed) {
    this(databaseName, seed, null);
  }

  @Override
  public String category() {
    return "mysql";
  }

  /**
   * Placeholder resource name ({@code mysql-pending-<slotId>}): once driver acquire succeeds and
   * returns AcquireResult, the engine overwrites it with the final resourceName (mysql writes back
   * the full database name, following the mechanism in the {@link SlotSpec#resourceName} javadoc
   * and the minio precedent).
   */
  @Override
  public String resourceName(String slotId) {
    return "mysql-pending-" + slotId;
  }

  /** Database name suffix. */
  @JsonProperty("databaseName")
  public String databaseName() {
    return databaseName;
  }

  /**
   * Seed sub-spec (the mysql implementation of the polymorphic contract {@link SlotSpec#seed()};
   * JSON property {@code "seed"}, consistent with es/pg/redis).
   */
  @Override
  @JsonProperty("seed")
  public MysqlSeedSpec seed() {
    return seed;
  }

  /**
   * Whether database-level CREATE DATABASE privilege is explicitly requested (null/false = not
   * granted).
   */
  @JsonProperty("createSchemaPrivilege")
  public Boolean createSchemaPrivilege() {
    return createSchemaPrivilege;
  }
}
