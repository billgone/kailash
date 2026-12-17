/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Translator from the consumer's {@link EsSlotSpec} to the engine↔driver contract parameters
 * (2026-10-11 privileged-execution consolidation design §2.2/§2.3 - materialization moved to
 * provision).
 *
 * <p>Shell parameters (indexSuffix/credential group/version) go into {@link ShellSpec} -
 * indexSuffix is placed in only after passing {@link EsIndexSuffixValidator}; content (indexConfig
 * + seedDocs + template declarations) goes into {@link EsSeedPayload} - index creation moves to
 * provision and runs with the slot's own credentials, templates are installed by the driver with
 * admin credentials on the slot's behalf (2026-10 m6: the cluster-level {@code templatePrivilege}
 * grant is removed and installation is confined to the trusted path), and acquire no longer touches
 * content.
 */
public final class EsSpecTranslator {
  private EsSpecTranslator() {}

  /**
   * Shell parameter translation: indexSuffix goes into {@code suffix} after validation (null/empty
   * passed through as null); base-class shell fields are passed through field by field
   * (createSchemaPrivilege has no ES semantics and is always null).
   *
   * @throws com.wxcount.common.exception.BadRequestException invalid indexSuffix
   */
  public static ShellSpec toShellSpec(EsSlotSpec spec) {
    String suffix =
        spec.indexSuffix() == null || spec.indexSuffix().isEmpty()
            ? null
            : EsIndexSuffixValidator.validate(spec.indexSuffix(), "indexSuffix");

    if (suffix == null && Boolean.TRUE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "elasticsearch driver: precreateResource=true requires indexSuffix (no name to materialize)");
    }
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Content translation: indexConfig, seedDocs and template declarations all go into {@link
   * EsSeedPayload} (structure + data + templates applied together in phase two); if all three are
   * empty, returns {@code null}.
   *
   * <p>Template names pass the {@link EsIndexSuffixValidator} whitelist fail-fast in this step (an
   * invalid identifier never reaches the driver, let alone the instance; same translation-time
   * validation pattern as indexSuffix); the body's {@code index_patterns} prefix check belongs to
   * the driver before installing (the group hex is not derived yet at this point, so the
   * translation layer cannot check it).
   */
  public static EsSeedPayload toSeedPayload(EsSlotSpec spec) {

    if (spec.indexSuffix() == null
        && (spec.indexConfig() != null || (spec.seed() != null && !spec.seed().isEmpty()))) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          spec.indexConfig() != null
              ? "elasticsearch driver: indexConfig requires indexSuffix (structure belongs to a named index)"
              : "elasticsearch driver: seed requires indexSuffix (seed belongs to a named index)");
    }
    List<EsTemplateDeclaration> templates = validatedTemplates(spec.templates());

    List<Map<String, Object>> seedDocs =
        spec.seed() == null ? List.<Map<String, Object>>of() : spec.seed().seedDocs();
    boolean noContent = spec.indexConfig() == null && seedDocs.isEmpty() && templates.isEmpty();
    if (noContent && Boolean.TRUE.equals(spec.precreateResource())) {
      return new EsSeedPayload(null, seedDocs, templates);
    }
    if (noContent) {
      return null;
    }
    return new EsSeedPayload(spec.indexConfig(), seedDocs, templates);
  }

  /**
   * Direct content translation (low-level assembly of structure + data): produces a payload when
   * either {@code indexConfig} or seedDocs is non-empty (carries no templates - templates follow
   * the spec's declarations through the bulk translation).
   */
  public static EsSeedPayload toSeedPayload(JsonNode indexConfig, EsSeedSpec seed) {
    List<Map<String, Object>> seedDocs =
        seed == null ? List.<Map<String, Object>>of() : seed.seedDocs();
    if (indexConfig == null && seedDocs.isEmpty()) {
      return null;
    }
    return new EsSeedPayload(indexConfig, seedDocs, List.of());
  }

  /**
   * Two-argument merge for the standalone provision channel: data = the request seed (empty → no-op
   * null - verbatim equivalent of the old "empty seed = driver no-op"); the structural base = the
   * slot row's finalized indexConfig (ka_slot.spec column). Carries no templates - templates belong
   * to the declarative installation of the integrated acquire path; standalone provision only tops
   * up data.
   */
  public static EsSeedPayload toSeedPayload(EsSlotSpec persistedSpec, EsSeedSpec requestSeed) {
    if (requestSeed == null || requestSeed.isEmpty()) {
      return null;
    }
    return toSeedPayload(persistedSpec.indexConfig(), requestSeed);
  }

  /**
   * Passes each template name through the {@link EsIndexSuffixValidator} whitelist (fail-fast at
   * translation time - the name goes into the driver's URL path). A null/empty list is passed
   * through as-is (not declared = no templates); null elements are already rejected by {@code
   * EsSlotSpec}'s constructor normalization.
   */
  private static List<EsTemplateDeclaration> validatedTemplates(
      List<EsTemplateDeclaration> templates) {
    if (templates == null) {
      return List.of();
    }
    for (EsTemplateDeclaration template : templates) {
      EsIndexSuffixValidator.validate(template.name(), "templates[].name");
    }
    return templates;
  }
}
