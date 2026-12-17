/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.regex.Pattern;

/**
 * RabbitMQ identifier validator (mirrors the {@code MysqlIdentifierValidator} two-tier whitelist
 * discipline).
 *
 * <p><b>Why validation is required</b>: vhost/user names flow through Management REST path segments
 * and AMQP metadata — although the facade URL-encodes path segments (a much smaller injection
 * surface than mysql's DDL concatenation), the whitelist still constrains the name shape itself
 * (paired with the {@code kg-}/{@code ku_} derived-name scheme; it blocks control
 * characters/whitespace/slashes — inputs that would break REST paths and log observability).
 * RabbitMQ has no MySQL 64-character hard limit; the length bound follows the mysql tier (one
 * discipline, no second scheme invented).
 *
 * <p><b>Two whitelist tiers</b>:
 *
 * <ul>
 *   <li>suffix ({@link #validateSuffix}): {@code ^[a-z][a-z0-9_-]{0,50}$}
 *   <li>full identifier ({@link #validateIdentifier}): {@code ^[a-z][a-z0-9_-]{0,62}$} (shared by
 *       vhost names and user names)
 * </ul>
 *
 * <p><b>Failure semantics</b>: illegal input throws {@link BadRequestException} directly ({@link
 * SlotErrorCode#SPEC_FIELD_INVALID}, HTTP 400, preserveRawMessage — the three-part message reaches
 * the response surface verbatim) — fail-fast, no fallback.
 *
 * <p>Static utility class, stateless, thread-safe.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class RabbitmqIdentifierValidator {

  /**
   * Suffix whitelist: starts lowercase, then lowercase/digits/_/-, ≤51 (the kg-&lt;8hex&gt;- prefix
   * is 12 chars; 12 + 51 ≤ 63, same bound as mysql).
   */
  private static final Pattern SUFFIX = Pattern.compile("^[a-z][a-z0-9_-]{0,50}$");

  /** Full identifier whitelist: ≤63 (shared by vhost names and user names, same bound as mysql). */
  private static final Pattern IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_-]{0,62}$");

  private RabbitmqIdentifierValidator() {

  }

  /**
   * Validates that the string is a legal RabbitMQ vhost name suffix. Throws {@link
   * BadRequestException} when illegal (including null/empty).
   *
   * @param suffix the suffix to validate (external input, e.g. {@code it_shared})
   * @param fieldName field name in the caller's context (feeds the first part of the three-part
   *     message, e.g. {@code vhostName})
   * @return the input itself (returned as-is when legal)
   * @throws BadRequestException the input is illegal (null/empty/regex mismatch) — HTTP 400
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
              + "' is invalid: rabbitmq vhost suffix must match"
              + " ^[a-z][a-z0-9_-]{0,50}$ (lowercase first, then lowercase/digits/_/-, <= 51);"
              + " use lowercase/digits/_/-");
    }
    return suffix;
  }

  /**
   * Validates that the string is a legal RabbitMQ identifier (shared by vhost names and user
   * names). Throws {@link BadRequestException} when illegal (including null/empty).
   *
   * @param name the identifier to validate (e.g. {@code kg-abc12345-it_x})
   * @param fieldName field name in the caller's context (feeds the first part of the three-part
   *     message, e.g. {@code resourceName})
   * @return the input itself (returned as-is when legal)
   * @throws BadRequestException the input is illegal (null/empty/regex mismatch) — HTTP 400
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
              + "' is invalid: rabbitmq identifier must match"
              + " ^[a-z][a-z0-9_-]{0,62}$ (lowercase first, then lowercase/digits/_/-, <= 63);"
              + " use lowercase/digits/_/-");
    }
    return name;
  }
}
