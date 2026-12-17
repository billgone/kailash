/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * ES slot spec (category="elasticsearch").
 *
 * <p>class + fields instead of a record: a record cannot extend the abstract base class {@link
 * SlotSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern. This class's record-style accessors
 * ({@code indexSuffix()} etc., no get prefix) are not auto-detected as properties on a plain class,
 * so {@link JsonProperty} is declared explicitly to pin the property names (serialization and
 * deserialization both rely on the annotation, matching Jackson 3's manual contract style outside
 * records).
 *
 * <p>Validation (jakarta.validation, following the tangka-sdk {@code RegisterRequest} pattern):
 * indexSuffix is <b>nullable</b> (null = namespace-only slot, see "index suffix semantics" below;
 * when non-null, its content validity - non-blank/character whitelist - is enforced fail-fast by
 * the driver's {@code EsIndexSuffixValidator} at the acquire boundary, and the bean validation
 * layer does not constrain it further); indexConfig is nullable (the driver pseudocode in
 * kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §4.2, {@code if (esSpec.indexConfig() != null)}, requires null to be legal); annotations sit on
 * the fields (Bean Validation validates private final fields via field access by default); seed is
 * nullable (nullable from the first release), and when non-null {@code @Valid} triggers nested
 * validation; templates is nullable (null/empty = no template declarations, see {@link
 * EsTemplateDeclaration} for the declarative install-on-behalf semantics). When {@link
 * com.wxcount.kailash.sdk.dto.AcquireRequest#spec()} is annotated {@code @Valid}, nested validation
 * cascades into this class's fields.
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: at
 * acquire time the parent spec is already a concrete type, so deserialization needs no {@code
 * category} discriminator field (the acquire payload in
 * kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §3.2, {@code "seed": { "seedDocs": [...] }}, carries no category). {@code
 * defaultImpl=EsSeedSpec.class} guarantees that a missing {@code category} falls back to this
 * class; with a {@code category} present, dispatch goes by subtype.
 *
 * <p><b>Index suffix semantics</b> (2026-08-28 design): {@code indexSuffix} is only a suffix, not
 * the full index name. At acquire the driver derives the full index name {@code kg-<8hex>-<suffix>}
 * (hyphenated form; ES index name rules compatible with the kg- prefix: lowercase, {@code -}/{@code
 * _}, ≤255). Since 2026-09-16, <b>naming and materialization are decoupled</b> (design {@code
 * kailash/docs/superpowers/specs/2026-09-16-kailash-es-precreate-resource-design.md}): the suffix
 * is nullable (null = namespace-only slot - delivers credentials only, creates no index), and
 * whether an index is created is controlled orthogonally by the base class's {@code
 * precreateResource}.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("elasticsearch")
public class EsSlotSpec extends SlotSpec {
  /**
   * Index name suffix (the driver derives {@code kg-<8hex>-<suffix>} - the hyphenated form).
   *
   * <p><b>Nullable = namespace-only slot</b> (design 2026-09-16, contract matrix rows 3/8): when
   * null the driver creates only the user/role credentials and no index at all, and {@code
   * resourceName} returns the bare prefix {@code kg-<8hex>-} - the consumer manages creation and
   * structure of named indexes itself (naming and materialization decoupled: naming ≠ creating).
   * When non-null, the suffix is the naming anchor and whether an index is created is controlled
   * orthogonally by {@code precreateResource}; content validity (non-blank/character whitelist) is
   * enforced fail-fast by the driver's {@code EsIndexSuffixValidator} at the acquire boundary.
   */
  @Schema(
      description =
          "Index name suffix (full name = kg-<8hex>-<suffix>). Null = namespace-only slot: "
              + "no index created, resourceName returns the bare prefix. Naming and materialization "
              + "are orthogonal (see precreateResource).")
  private final String indexSuffix;

  /**
   * Create-index configuration (arbitrary JSON: settings / mappings / aliases etc.; an empty object
   * {@code {}} means "use defaults"). Nullable - the default materialization rule is <b>create an
   * index iff this field is present</b> (design 2026-09-16, contract matrix rows 1/2); only null +
   * explicit {@code precreateResource=true} creates a bare index (dynamic mapping, usually a
   * footgun, row 5). An explicit JSON {@code null} is equivalent to a missing field (normalized to
   * java null at construction - Jackson 3 binds an explicit null to a NullNode instance, see the
   * constructor comment).
   */
  @Schema(
      description =
          "Inline create-index body (mappings/settings). Requires indexSuffix (400 otherwise). "
              + "Default precreate resolution: materialize iff this is present; null + explicit "
              + "precreateResource=true creates a BARE index (dynamic mapping - usually a footgun).")
  private final JsonNode indexConfig;

  /** Initialization seed (loaded into the index at provision; nullable). */
  @Schema(description = "Optional seed: documents indexed into the index at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = EsSeedSpec.class)
  @JsonSubTypes(@Type(value = EsSeedSpec.class, name = "elasticsearch"))
  private final EsSeedSpec seed;

  /**
   * Declarative index template list (installed by kailash on the slot's behalf; nullable - null or
   * empty = no template declarations).
   *
   * <p>Each {@link EsTemplateDeclaration} name passes the {@link EsIndexSuffixValidator} whitelist
   * (fail-fast at the translation layer), and the final template name is {@code
   * kg-<group-hex>-<name>}; every entry of the body's {@code index_patterns} must start with this
   * group's prefix, validated by the driver before installing. Template installation no longer
   * grants the {@code manage_index_templates} cluster privilege to the slot user (the removed
   * {@code templatePrivilege} switch) - an index template is a cluster-global object and that
   * privilege cannot be scoped by template name; declaring + installing on behalf locks the
   * installation into a trusted path (2026-10 m6 security fix).
   *
   * <p>The group hex is derived randomly at acquire time, so before acquiring, the consumer cannot
   * write an {@code index_patterns} starting with the real hex - the body may carry {@link
   * EsTemplateDeclaration#GROUP_PREFIX_PLACEHOLDER} ({@code {GROUP_PREFIX}}) as a placeholder; the
   * driver replaces it with the real group prefix before validating, and the replaced body is what
   * gets sent to ES. Declarations without the placeholder keep the old behavior (must start with
   * the group prefix literally).
   *
   * <p>At construction, null elements are rejected explicitly and non-null input is defensively
   * copied into an immutable list (same pattern as {@code PgSeedSpec.seedSql}).
   */
  @Schema(
      description =
          "Declarative index templates installed by kailash (admin) on behalf of the slot. Each"
              + " name is a suffix (final name = kg-<group-hex>-<name>); each body's index_patterns"
              + " must start with the slot group prefix. The group hex is derived randomly at"
              + " acquire time, so a body may contain the literal placeholder {GROUP_PREFIX}"
              + " anywhere - the driver replaces it with the real group prefix before validation"
              + " and installs the replaced body (a body without the placeholder must start its"
              + " index_patterns literally with kg-<group-hex>-). Null/empty = no templates.")
  private final List<EsTemplateDeclaration> templates;

  @SuppressWarnings("PMD.NullAssignment")
  public EsSlotSpec(
      @JsonProperty("indexSuffix") String indexSuffix,
      @JsonProperty("indexConfig") JsonNode indexConfig,
      @JsonProperty("seed") EsSeedSpec seed,
      @JsonProperty("templates") List<EsTemplateDeclaration> templates) {
    this.indexSuffix = indexSuffix;

    this.indexConfig = indexConfig == null || indexConfig.isNull() ? null : indexConfig;
    this.seed = seed == null ? new EsSeedSpec(List.of()) : seed;
    this.templates = normalizeTemplates(templates);
  }

  /**
   * Three-argument convenience constructor (declares no templates - equivalent to passing null to
   * the four-argument one).
   *
   * <p>For Java consumers' convenience only; not involved in JSON deserialization (no {@link
   * JsonProperty} annotation - Jackson uses the four-argument properties creator and ignores this
   * overload, so it cannot create creator ambiguity; same precedent as the pg two-argument
   * convenience constructor).
   */
  public EsSlotSpec(String indexSuffix, JsonNode indexConfig, EsSeedSpec seed) {
    this(indexSuffix, indexConfig, seed, null);
  }

  @Override
  public String category() {
    return "elasticsearch";
  }

  /**
   * Placeholder resource name ({@code es-pending-<slotId>}): once driver.acquire succeeds and
   * returns an AcquireResult, the engine overwrites it with the final resourceName (ES writes back
   * the full index name; same precedent as pg {@code pg-pending-}/minio {@code minio-bucket-}).
   */
  @Override
  public String resourceName(String slotId) {
    return "es-pending-" + slotId;
  }

  /** Index name suffix. */
  @JsonProperty("indexSuffix")
  public String indexSuffix() {
    return indexSuffix;
  }

  @JsonProperty("indexConfig")
  public JsonNode indexConfig() {
    return indexConfig;
  }

  @Override
  @JsonProperty("seed")
  public EsSeedSpec seed() {
    return seed;
  }

  /**
   * Declarative index template list (null = not declared; element semantics in {@link
   * EsTemplateDeclaration}).
   */
  @JsonProperty("templates")
  public List<EsTemplateDeclaration> templates() {
    return templates;
  }

  /**
   * Normalizes templates (null → null = not declared; null elements rejected explicitly, then
   * defensive copy): {@link List#copyOf} throws a bare NPE on a null element (no message - a JSON
   * explicit {@code [null]} triggers it during deserialization; the error shape is unfriendly and
   * the element cannot be located), so each element is checked first and an {@link
   * IllegalArgumentException} carrying the index is thrown (a null declaration passed through to
   * the driver would NPE while building the template name; the caller is expected to fix its
   * input).
   *
   * <p>null and an empty list carry three-state semantics (not declared ≠ declared as an empty
   * list): the driver treats null as "install no templates"; an empty list also installs none but
   * is semantically an explicit declaration - null is preserved so REST serialization distinguishes
   * them instead of collapsing into an empty collection. Same convention as {@code indexConfig}'s
   * null = no structure (see the constructor comment) and the null↔empty symmetry precedent of
   * {@code InstanceEntity.AttributesConverter}.
   */

  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  private static List<EsTemplateDeclaration> normalizeTemplates(
      List<EsTemplateDeclaration> templates) {
    if (templates == null) {
      return null;
    }
    for (int i = 0; i < templates.size(); i++) {
      if (templates.get(i) == null) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT,
            "templates must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(templates);
  }
}
