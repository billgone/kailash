/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.regex.Pattern;

/**
 * MySQL identifier validator (SQL injection prevention).
 *
 * <p><b>Why validation is required</b>: MySQL DDL and account DDL cannot be parameterized — {@code
 * ?} placeholders apply to values only, not to identifiers (database names / user names).
 * Therefore, externally supplied identifiers must pass the whitelist regex before being
 * concatenated into SQL; otherwise malicious input (e.g. {@code ' OR 1=1 --}, {@code a;b}) can
 * execute arbitrary SQL directly.
 *
 * <p><b>Two whitelist tiers</b>:
 *
 * <ul>
 *   <li>Suffix ({@link #validateSuffix}): {@code ^[a-z][a-z0-9_-]{0,50}$} — starts with a lowercase
 *       letter, followed by lowercase/digits/{@code _}/{@code -}, up to 51 characters. This
 *       reserves 12 characters for the driver's full-name prefix {@code kg-<8hex>-}: 12 + 51 = 63 ≤
 *       MySQL's 64-character hard limit.
 *   <li>Full identifier ({@link #validateIdentifier}): {@code ^[a-z][a-z0-9_-]{0,62}$} — shared by
 *       database names/user names, up to 63 characters (1 character of headroom within the 64 hard
 *       limit).
 * </ul>
 *
 * <p><b>Snapshot/replay wide validation</b> ({@link #isValidSnapshotIdentifier}): table/column
 * names may come from consumer seedSql-created tables — MySQL allows quoted identifiers containing
 * uppercase, spaces, Unicode, etc.; a strict whitelist would reject legitimate tables, so this
 * check only blocks injection-structural characters (backtick/NUL) and lengths over 64.
 *
 * <p><b>databaseName nullability semantics</b>: at the spec level {@code databaseName} is an
 * optional suffix (null/empty = the driver derives a purely random name {@code kg-<8hex>}), and
 * callers skip validation for null — this class only guarantees "if provided, it is valid"; a null
 * that reaches it is rejected (fail-fast, no fallback).
 *
 * <p><b>Failure semantics</b>: invalid input throws {@link BadRequestException} directly ({@link
 * SlotErrorCode#SPEC_FIELD_INVALID}, HTTP 400, preserveRawMessage — the three-part message reaches
 * the response surface verbatim). The SQL never reaches MySQL.
 *
 * <p>Static utility class: stateless and thread-safe.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class MysqlIdentifierValidator {

  /**
   * Suffix whitelist: starts lowercase, then lowercase/digits/_/-, up to 51 (kg-&lt;8hex&gt;-
   * prefix takes 12; 12 + 51 ≤ 63, within MySQL's 64).
   */
  private static final Pattern SUFFIX = Pattern.compile("^[a-z][a-z0-9_-]{0,50}$");

  /**
   * Full identifier whitelist: up to 63 (database/user names; 1 character of headroom within
   * MySQL's 64-character hard limit).
   */
  private static final Pattern IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_-]{0,62}$");

  private MysqlIdentifierValidator() {

  }

  /**
   * Validates that the string is a legal MySQL database name suffix. Throws {@link
   * BadRequestException} if invalid (including null/empty).
   *
   * <p>The return value is the input itself (already validated), so callers can use it directly.
   *
   * @param suffix the suffix to validate (external input, e.g. {@code it_shared})
   * @return the input itself (returned unchanged when valid)
   * @throws BadRequestException if the input is invalid (null/empty/regex mismatch) — HTTP 400
   */
  public static String validateSuffix(String suffix, String fieldName) {
    if (suffix == null || suffix.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, fieldName + " must not be blank");
    }
    if (!SUFFIX.matcher(suffix).matches()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + suffix
              + "' is invalid: mysql database suffix must match"
              + " ^[a-z][a-z0-9_-]{0,50}$ (lowercase first, then lowercase/digits/_/-, <= 51);"
              + " use lowercase/digits/_/-");
    }
    return suffix;
  }

  /**
   * Validates that the string is a legal MySQL identifier (shared by database names/user names).
   * Throws {@link BadRequestException} if invalid (including null/empty).
   *
   * <p>The return value is the input itself (already validated), so callers can use it directly.
   *
   * @param name the identifier to validate (e.g. {@code kg-abc12345-it_x})
   * @return the input itself (returned unchanged when valid)
   * @throws BadRequestException if the input is invalid (null/empty/regex mismatch) — HTTP 400
   */
  public static String validateIdentifier(String name, String fieldName) {
    if (name == null || name.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, fieldName + " must not be blank");
    }
    if (!IDENTIFIER.matcher(name).matches()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + name
              + "' is invalid: mysql identifier must match"
              + " ^[a-z][a-z0-9_-]{0,62}$ (lowercase first, then lowercase/digits/_/-, <= 63);"
              + " use lowercase/digits/_/-");
    }
    return name;
  }

  /**
   * Wide validation for snapshot/replay identifiers (security ledger C1, 2026-10-12): table/column
   * names come from consumer seedSql-created tables — MySQL allows quoted identifiers containing
   * uppercase, spaces, Unicode, etc.; no character-class whitelist is applied here (to avoid
   * rejecting legitimate tables), only injection-structural characters and over-length are blocked:
   * invalid if the name contains a backtick (the quote-escape primitive for SQL concatenation), a
   * NUL, or more than 64 characters (MySQL's identifier hard limit).
   *
   * <p>Layered separately from {@link #validateIdentifier} (the acquire side: a strict lowercase
   * whitelist for database/user names) — this method serves only snapshot collection and restore
   * replay, and the failure semantics are decided by the caller (driver) via
   * SNAPSHOT_FAILED/RESTORE_FAILED, hence a boolean return instead of a BadRequestException.
   *
   * @param name a table or column name (from information_schema / JDBC metadata / snapshot payload)
   * @return true = safe to concatenate; false = reject
   */
  public static boolean isValidSnapshotIdentifier(String name) {
    return name != null && name.indexOf('`') < 0 && name.indexOf('\0') < 0 && name.length() <= 64;
  }
}
