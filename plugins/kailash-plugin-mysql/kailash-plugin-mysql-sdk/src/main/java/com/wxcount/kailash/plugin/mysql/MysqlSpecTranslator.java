/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer-facing {@link MysqlSlotSpec} to the new engine↔driver contract
 * parameters (privileged-execution consolidation design, 2026-10-11, §2.2).
 *
 * <p>Shell parameters (databaseName/switches/credential group/version) go into {@link ShellSpec} —
 * databaseName is put in only after passing the {@link MysqlIdentifierValidator} suffix whitelist,
 * failing fast (400) when invalid; the content (seedSql) goes into {@link MysqlSeedPayload} —
 * executed by the slot user in phase two.
 */
public final class MysqlSpecTranslator {
  private MysqlSpecTranslator() {}

  /**
   * Shell parameter translation: databaseName is validated and goes into {@code suffix} (null/empty
   * passes through as null — the REST layer already intercepts; this branch defends legacy call
   * paths); base-class shell fields and {@code createSchemaPrivilege} pass through field by field.
   *
   * @throws com.wxcount.common.exception.BadRequestException if databaseName is invalid (not
   *     matching the suffix whitelist shape)
   */
  public static ShellSpec toShellSpec(MysqlSlotSpec spec) {
    String suffix =
        spec.databaseName() == null || spec.databaseName().isEmpty()
            ? null
            : MysqlIdentifierValidator.validateSuffix(spec.databaseName(), "databaseName");
    return new ShellSpec(
        suffix,
        spec.precreateResource(),
        spec.requestedCredentials(),
        spec.version(),
        spec.createSchemaPrivilege(),
        null);
  }

  /**
   * Content translation: non-empty seedSql goes into {@link MysqlSeedPayload}; an empty seed
   * returns {@code null}.
   */
  public static MysqlSeedPayload toSeedPayload(MysqlSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  /**
   * Direct content translation (used by the standalone provision channel — seedSql is the request
   * seed as-is); an empty seed returns {@code null}.
   */
  public static MysqlSeedPayload toSeedPayload(MysqlSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new MysqlSeedPayload(seed.seedSql());
  }
}
