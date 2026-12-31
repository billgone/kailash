/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

/**
 * PG slot spec (category="postgresql").
 *
 * <p>class + fields instead of a record: a record cannot extend the abstract base class {@link
 * SlotSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern. This class's record-style accessors
 * ({@code schemaSuffix()} etc., no get prefix) are not auto-detected as properties on a plain
 * class, so {@link JsonProperty} is declared explicitly to pin the property names (serialization
 * and deserialization both rely on the annotation, matching Jackson 3's manual contract style
 * outside records).
 *
 * <p>Validation (jakarta.validation, following the tangka-sdk {@code RegisterRequest} pattern):
 * schemaSuffix is required and non-blank; annotations sit on the fields (Bean Validation validates
 * private final fields via field access by default); seed is nullable (nullable from the first
 * release), and when non-null {@code @Valid} triggers nested validation. When {@link
 * com.wxcount.kailash.sdk.dto.AcquireRequest#spec()} is annotated {@code @Valid}, nested validation
 * cascades into this class's fields.
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: at
 * acquire time the parent spec is already a concrete type, so deserialization needs no {@code
 * category} discriminator field (the acquire payload in
 * kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §3.2, {@code "seed": { "seedSql": [...] }}, carries no category). {@code
 * defaultImpl=PgSeedSpec.class} guarantees that a missing {@code category} falls back to this
 * class; with a {@code category} present, dispatch goes by subtype.
 *
 * <p><b>Schema suffix semantics</b> (2026-08-28 design): {@code schemaSuffix} is only a suffix, not
 * the full schema name. At acquire the driver derives the full schema name {@code
 * kg_<8hex>_<suffix>} - the underscore variant (PG unquoted identifiers exclude hyphens, aligned
 * with the Global Constraint).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("postgresql")
public class PgSlotSpec extends SlotSpec {
  /**
   * Schema name suffix (the driver derives {@code kg_<8hex>_<suffix>} - the underscore variant; PG
   * unquoted identifiers exclude hyphens).
   */
  @Schema(
      description =
          "Required schema name suffix; the driver derives the full schema name "
              + "kg_<8hex>_<suffix> (underscore variant - PG unquoted identifiers exclude hyphens).")
  @NotBlank
  private final String schemaSuffix;

  /** Initialization seed (executed inside the schema at provision; nullable). */
  @Schema(description = "Optional seed: SQL statements executed inside the schema at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = PgSeedSpec.class)
  @JsonSubTypes(@Type(value = PgSeedSpec.class, name = "postgresql"))
  private final PgSeedSpec seed;

  /**
   * Explicitly requests database-level CREATE SCHEMA privilege (nullable tri-state: null/false =
   * not granted, true = granted).
   *
   * <p>PG's {@code CREATE SCHEMA IF NOT EXISTS} checks the <b>database-level</b> CREATE privilege
   * regardless of whether the schema already exists or whether the role owns it (verified
   * experimentally) - the IT self-managed schema setups (shared_it_*, tenant_*,
   * TenantFlywayMigrator scenarios) need the slot role to create its own schemas, so when
   * explicitly requested the driver grants {@code GRANT CREATE ON DATABASE current_database() TO
   * <role>} - the database name is taken dynamically via {@code current_database()} (per-instance,
   * depending on which instance the slot lands on); PG has no schema-name-scoped wildcard grant, so
   * it can only be database-level. Not granted by default (least privilege).
   *
   * <p>Credential group semantics: the role is shared at group level; any slot in the group
   * requesting it gets the grant (idempotent GRANT, re-granting raises no error); on deprovision it
   * disappears with DROP ROLE - nothing to reclaim.
   */
  @Schema(
      description =
          "Tri-state: true grants database-level CREATE (GRANT CREATE ON DATABASE) so the slot "
              + "role can create its own schemas; default not granted (least privilege).")
  private final Boolean createSchemaPrivilege;

  /**
   * Three-argument full constructor (JSON properties creator - Jackson deserialization uses this
   * one).
   */
  public PgSlotSpec(
      @JsonProperty("schemaSuffix") String schemaSuffix,
      @JsonProperty("seed") PgSeedSpec seed,
      @JsonProperty("createSchemaPrivilege") Boolean createSchemaPrivilege) {
    this.schemaSuffix = schemaSuffix;
    this.seed = seed == null ? new PgSeedSpec(List.of()) : seed;
    this.createSchemaPrivilege = createSchemaPrivilege;
  }

  /**
   * Two-argument convenience constructor (does not request createSchemaPrivilege - equivalent to
   * passing null to the three-argument one).
   *
   * <p>For Java consumers' convenience only; not involved in JSON deserialization (no {@link
   * JsonProperty} annotation - Jackson uses the three-argument properties creator and ignores this
   * overload, so it cannot create creator ambiguity).
   */
  public PgSlotSpec(String schemaSuffix, PgSeedSpec seed) {
    this(schemaSuffix, seed, null);
  }

  @Override
  public String category() {
    return "postgresql";
  }

  /**
   * Placeholder resource name ({@code pg-pending-<slotId>}): once driver.acquire succeeds and
   * returns an AcquireResult, the engine overwrites it with the final resourceName (PG writes back
   * the full schema name; same precedent as minio {@code minio-bucket-}/redis {@code redis-db-}).
   *
   * <p>The driver treats this exact name as a no-op during deprovision because the acquire has not
   * yet supplied an addressable schema or role.
   */
  @Override
  public String resourceName(String slotId) {
    return pendingResourceName(slotId);
  }

  /** Returns the acquire placeholder shared by the spec and the driver's no-op check. */
  public static String pendingResourceName(String slotId) {
    return "pg-pending-" + slotId;
  }

  /** Schema name suffix. */
  @JsonProperty("schemaSuffix")
  public String schemaSuffix() {
    return schemaSuffix;
  }

  @Override
  @JsonProperty("seed")
  public PgSeedSpec seed() {
    return seed;
  }

  /**
   * Whether database-level CREATE SCHEMA privilege was explicitly requested (null/false = not
   * granted).
   */
  @JsonProperty("createSchemaPrivilege")
  public Boolean createSchemaPrivilege() {
    return createSchemaPrivilege;
  }
}
