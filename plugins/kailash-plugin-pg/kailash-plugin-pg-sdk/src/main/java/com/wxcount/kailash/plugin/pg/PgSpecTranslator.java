/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer's {@link PgSlotSpec} to the engine↔driver contract parameters
 * (2026-10-11 privileged-execution consolidation design §2.2).
 *
 * <p>Shell parameters (suffix/switches/credential group/version) go into {@link ShellSpec} - the
 * suffix is placed in only after passing the {@link PgIdentifierValidator} whitelist; illegal input
 * fails fast (400) and the DDL never touches the instance; content (seedSql) goes into {@link
 * PgSeedPayload} - executed in phase two with the slot's own credentials, out of reach of admin
 * credentials at the type level.
 */
public final class PgSpecTranslator {
  private PgSpecTranslator() {}

  /**
   * Shell parameter translation: schemaSuffix goes into {@code suffix} after validation (null/empty
   * passed through as null - the REST layer's {@code @NotBlank} already blocks it; this branch
   * defends existing call paths); the base-class shell fields
   * (precreateResource/requestedCredentials/version) and {@code createSchemaPrivilege} are passed
   * through field by field.
   *
   * @throws com.wxcount.common.exception.BadRequestException illegal suffix (not in the whitelist
   *     shape)
   */
  public static ShellSpec toShellSpec(PgSlotSpec spec) {
    String suffix =
        spec.schemaSuffix() == null || spec.schemaSuffix().isEmpty()
            ? null
            : PgIdentifierValidator.validate(spec.schemaSuffix(), "schemaSuffix");
    return new ShellSpec(
        suffix,
        spec.precreateResource(),
        spec.requestedCredentials(),
        spec.version(),
        spec.createSchemaPrivilege(),
        null);
  }

  /**
   * Content translation: non-empty seedSql goes into {@link PgSeedPayload}; an empty seed returns
   * {@code null} (the engine decides the phase-two no-op).
   */
  public static PgSeedPayload toSeedPayload(PgSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  /**
   * Direct content translation (for the standalone provision channel - seedSql = the request seed
   * as-is); an empty seed returns {@code null}.
   */
  public static PgSeedPayload toSeedPayload(PgSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new PgSeedPayload(seed.seedSql());
  }
}
