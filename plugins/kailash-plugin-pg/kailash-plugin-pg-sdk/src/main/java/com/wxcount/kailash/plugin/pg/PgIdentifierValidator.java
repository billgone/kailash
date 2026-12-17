/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.regex.Pattern;

/**
 * PG identifier validator (SQL injection prevention,
 * kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §5.3).
 *
 * <p><b>Why validation is required</b>: PG DDL cannot be parameterized - {@code ?} placeholders
 * work for values only, not for identifiers (schema name / table name / column name). So externally
 * supplied schema names must pass the whitelist regex before being concatenated into a DDL string;
 * otherwise malicious input (e.g. {@code ' OR 1=1 --}, {@code a;b}) could execute arbitrary SQL
 * directly. PG identifier rule: {@code ^[a-zA-Z_][a-zA-Z0-9_]{0,62}$} (first character
 * letter/underscore, then letters/digits/underscores, 63-byte limit - the PG identifier hard
 * limit).
 *
 * <p><b>Failure semantics</b>: an illegal name throws {@link BadRequestException} directly ({@link
 * SlotErrorCode#SPEC_FIELD_INVALID}, HTTP 400, preserveRawMessage — the three-part message reaches
 * the response surface verbatim: field name + actual value / expected rule / fix guidance). The DDL
 * never reaches PG - this is fail-fast by design: no fallback (no fixing on the user's behalf, no
 * default value, no swallowing errors).
 *
 * <p><b>Where it is used</b>: {@code PostgresSlotDriver#acquire} (shell creation, validates
 * spec.schemaSuffix and the derived full schema name) + {@code PostgresSlotDriver#deprovision}
 * (teardown, validates slot.resourceName). Other drivers that concatenate PG identifiers also go
 * through this class - keeping a single validation standard.
 *
 * <p>Static utility class: stateless and thread-safe.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class PgIdentifierValidator {

  /**
   * PG identifier whitelist regex: first character letter/underscore, then
   * letters/digits/underscores, at most 63 characters
   * (kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
   * §5.3).
   *
   * <p>PG identifier naming rules
   * (kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
   * §5.3): unquoted identifiers must not start with a digit; must not contain characters other than
   * letters/digits/underscores; maximum length 63 bytes (errors after truncation - overlong names
   * cannot be created directly). This regex enforces these constraints strictly.
   */
  private static final Pattern PG_IDENTIFIER = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]{0,62}$");

  private PgIdentifierValidator() {

  }

  /**
   * Validates that a string is a legal PG identifier. Illegal input (including null/empty) throws
   * {@link BadRequestException}.
   *
   * <p>The return value is the input itself (validated as legal), so the caller can use it
   * directly.
   *
   * @param name identifier to validate (external input, e.g. a schema name)
   * @param fieldName field name in the caller's context (feeds the first part of the three-part
   *     message — the translation layer passes the spec field name such as {@code schemaSuffix},
   *     the driver's defense-in-depth passes {@code suffix}, the resourceName chain passes {@code
   *     resourceName})
   * @return the input itself (returned as-is when legal)
   * @throws BadRequestException illegal input (null/empty/regex mismatch) - HTTP 400
   */
  public static String validate(String name, String fieldName) {
    if (name == null || name.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, fieldName + " must not be blank");
    }
    if (!PG_IDENTIFIER.matcher(name).matches()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + name
              + "' is invalid: PG unquoted identifiers must match"
              + " ^[a-zA-Z_][a-zA-Z0-9_]{0,62}$; use underscores");
    }
    return name;
  }
}
