/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * slot provisioning spec (oneOf, dispatched by the {@code category} discriminator field).
 *
 * <p>The engine knows no concrete spec subclass — the base class carries no subclass list;
 * whichever {@code category} is written in the JSON, the payload dispatches to that subclass (e.g.
 * {@code PgSlotSpec} / {@code EsSlotSpec}). This is the key to the plugin architecture: adding a
 * new infra type adds only a plugin module, with zero engine code changes.
 *
 * <p>Mechanism: polymorphic serialization via Jackson {@link JsonTypeInfo} — on serialization the
 * {@code category} discriminator is written (its value taken from the subclass's
 * {@code @JsonTypeName}); on deserialization the value dispatches back to the subclass. How
 * subclasses become known to Jackson: a plugin provides subclass DTOs of this class (annotated
 * {@code @JsonTypeName}) + {@link com.wxcount.kailash.sdk.spi.SpecModule} registrations, and at
 * startup the engine registers the subclasses into the ObjectMapper per the registrations — Jackson
 * automatically builds the "name → class" mapping from {@code @JsonTypeName}.
 *
 * <p>Note: the annotations use the {@code com.fasterxml.jackson.annotation} package (Jackson 3
 * moved only the databind package name to {@code tools.jackson}; the annotations jar remains
 * com.fasterxml); consistent with existing sdk DTOs such as {@code QaStreamEvent}.
 *
 * <p><b>Immutability invariant</b>: a spec is finalized at acquire (persisted with the slot into
 * the {@code ka_slot.spec} column) and must thereafter be treated as read-only — {@code set*}
 * methods exist only as the Jackson deserialization entry points and do not constitute a license to
 * mutate after finalization. On the engine side this column uses {@code @Mutability(immutable)} (an
 * immutable MutabilityPlan) for dirty checking (by reference equality): if a driver mutates an
 * already-persisted spec in place, the changes are silently discarded — not persisted and without
 * any notice. Contract correctness rests on this convention; the framework does not enforce it.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
public abstract class SlotSpec {

  /**
   * Discriminator field: the category this spec corresponds to ("elasticsearch" / "postgresql" /
   * "hatchet" etc.).
   */
  public abstract String category();

  /**
   * slot resource name (the engine's initial value persisted to the entity during acquire; the
   * driver may override it with the final name via AcquireResult — redis writes back the dbIndex,
   * hatchet writes back the tenant UUID). Naming knowledge for each category is cohesive in its own
   * DTO.
   *
   * @param slotId the slot ID assigned by the engine (used for placeholder naming, e.g. redis
   *     {@code redis-db-<slotId>})
   * @return the initial resource name
   */
  public abstract String resourceName(String slotId);

  /**
   * seed sub-spec (default null = this category has no seed, e.g. hatchet).
   *
   * @return the seed sub-spec; categories without a seed return {@code null}
   */

  @SuppressWarnings("PMD.EmptyMethodInAbstractClassShouldBeAbstract")
  public SeedSpec seed() {
    return null;
  }

  /**
   * Requested credential group (nullable): slots in the same group share one account.
   *
   * <p>Non-null = a request to join the credential group identified by that username; the concrete
   * effect of the grouping — shared user/namespace/permission union — is defined by the driver. A
   * driver that does not support groups must fail fast on a non-null value (never silently ignore).
   * username+password are meaningful; the token field carries no request semantics.
   *
   * <p><b>Support matrix</b>: minio / postgresql / elasticsearch / mysql / rabbitmq support
   * credential groups; redis / hatchet / chrome / demo do not — a non-null value yields 400 {@code
   * INVALID_ARGUMENT} (guarded inside each driver's acquire, fail-fast).
   *
   * <p><b>Group affinity (engine placement behavior, consumers must know)</b>: a group is created
   * on one instance at first acquire, and subsequent acquires of the same group are placed only on
   * that instance — group credentials (e.g. a PG role) exist only on the group's instance and are
   * invalid if placed elsewhere. Two corollaries: ① a group's capacity cap = a single instance's
   * capacity, unrelated to the total number of instances in the pool; ② when the group's pinned
   * instance is at capacity or unhealthy, same-group acquire fails with 503 (NO_CAPACITY /
   * NO_AVAILABLE_INSTANCE) and is never re-placed onto another instance.
   */
  @Schema(
      description =
          "Optional credential group to join: slots acquired with the same username share one "
              + "account (sharing semantics per driver). Drivers that do not support groups fail "
              + "fast on a non-null value.")
  private SlotCredentials requestedCredentials;

  /**
   * Whether the driver pre-creates the resource entity at acquire (nullable, tri-state): null = the
   * driver default applies (the default is decided by the driver itself and documented in its own
   * javadoc); explicit true/false = a consumer override. A driver that does not support overriding
   * fails fast on a non-default value.
   *
   * <p><b>Per-plugin support matrix</b> (design 2026-09-16 {@code
   * kailash/docs/superpowers/specs/2026-09-16-kailash-es-precreate-resource-design.md}, the
   * per-plugin precreateResource behavior master table; per-plugin details in each kailash-plugin-*
   * module README):
   *
   * <ul>
   *   <li>elasticsearch: default = create only when indexConfig is present; true = create (without
   *       indexConfig a bare index is created, flagged in docs); false = not created (idempotently
   *       materialized when provision loads seed data)
   *   <li>minio: default = no bucket; true = create the bucket; false = not created (created when
   *       provision loads seed data)
   *   <li>postgresql / mysql / hatchet / rabbitmq: the resource entity is consumed by the app
   *       directly — default/true = create the empty shell entity; false = 400 (unsupported,
   *       fail-fast, never silently ignored)
   *   <li>redis: no resource entity (no action) — any non-null value yields 400
   *   <li>chrome / demo: no primary-resource-entity semantics (chrome = a browser context on a
   *       shared resident instance, demo = pure in-memory state) — any non-null value yields 400
   *       (unsupported, fail-fast, never silently ignored)
   * </ul>
   */
  @Schema(
      description =
          "Whether the driver materializes the primary resource at acquire. Tri-state Boolean: "
              + "null = driver default (per-driver, documented in each plugin README); explicit "
              + "true/false = consumer override, unsupported values fail fast with 400.")
  private Boolean precreateResource;

  /**
   * Resource version (optional, null = the plugin's default version), e.g. mysql's {@code "8.4"} /
   * {@code "9.x"}.
   *
   * <p>Legal values are constrained by the driver's {@code supportedVersions()} list and validated
   * uniformly by the engine.
   */
  @Schema(
      description =
          "Optional resource version (null = plugin default), e.g. \"8.4\" for mysql. Validated "
              + "against the driver's supportedVersions() and used as a placement filter on "
              + "matching healthy instances.")
  private String version;

  /**
   * slot timeout in seconds (<b>required</b>): every slot has a deadline.
   *
   * <p>Minimum 1 second, capped by {@code kailash.slot.max-timeout} (default 1h — tightened from 2h
   * on 2026-09-18); an out-of-range acquire yields 400. At acquire the engine derives the slot
   * deadline ({@code expiresAt}) from it, and the timeout reaper reclaims the slot automatically
   * when the deadline expires. <b>0/negative is not "never times out" but an invalid argument</b>;
   * a missing value (null) is rejected as 400 {@code wxcount.validation.failed} by jakarta
   * validation (nested validation via {@code @Valid} on the acquire endpoint).
   */
  @Schema(
      description =
          "Required slot TTL in seconds (min 1; capped by kailash.slot.max-timeout, default 1h). "
              + "The slot is reclaimed automatically when its deadline expires.")
  @NotNull
  private Integer timeoutSeconds;

  /**
   * Caller application identifier (required, ≤64) — "which suite", e.g. {@code qc-e2e} / {@code
   * code-it} / {@code kailash-it} / {@code kailash-e2e}.
   *
   * <p>The "who is using it" dimension of audit attribution (audit design
   * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §4.4-4:
   * ACQUIRE/RELEASE events carry callerApp + callerRun in detail_json).
   */
  @Schema(
      description =
          "Required caller application id (max 64 chars) - which suite is using the slot, e.g. "
              + "qc-e2e / code-it; audit attribution dimension.")
  @NotBlank
  @Size(max = 64)
  private String callerApp;

  /**
   * Caller run identifier (required, ≤64) — "which run" (a pytest run / mvn IT / CI run / manual
   * test round).
   *
   * <p>The "when it is used" dimension of audit attribution (same as {@link #callerApp}).
   */
  @Schema(
      description =
          "Required caller run id (max 64 chars) - which run of the suite is using the slot "
              + "(pytest run / mvn IT / CI run); audit attribution dimension.")
  @NotBlank
  @Size(max = 64)
  private String callerRun;

  @Schema(
      description =
          "Optional resource pool selection; null follows server and agent configuration.")
  @JsonProperty("pool")
  private PoolSpec pool;

  @JsonProperty("pool")
  public PoolSpec pool() {
    return pool;
  }

  @JsonProperty("pool")
  public void setPool(PoolSpec pool) {
    this.pool = pool;
  }

  @JsonProperty("requestedCredentials")
  public SlotCredentials requestedCredentials() {
    return requestedCredentials;
  }

  @JsonProperty("requestedCredentials")
  public void setRequestedCredentials(SlotCredentials requestedCredentials) {
    this.requestedCredentials = requestedCredentials;
  }

  @JsonProperty("precreateResource")
  public Boolean precreateResource() {
    return precreateResource;
  }

  @JsonProperty("precreateResource")
  public void setPrecreateResource(Boolean precreateResource) {
    this.precreateResource = precreateResource;
  }

  @JsonProperty("version")
  public String version() {
    return version;
  }

  @JsonProperty("version")
  public void setVersion(String version) {
    this.version = version;
  }

  @JsonProperty("timeoutSeconds")
  public Integer timeoutSeconds() {
    return timeoutSeconds;
  }

  @JsonProperty("timeoutSeconds")
  public void setTimeoutSeconds(Integer timeoutSeconds) {
    this.timeoutSeconds = timeoutSeconds;
  }

  @JsonProperty("callerApp")
  public String callerApp() {
    return callerApp;
  }

  @JsonProperty("callerApp")
  public void setCallerApp(String callerApp) {
    this.callerApp = callerApp;
  }

  @JsonProperty("callerRun")
  public String callerRun() {
    return callerRun;
  }

  @JsonProperty("callerRun")
  public void setCallerRun(String callerRun) {
    this.callerRun = callerRun;
  }
}
