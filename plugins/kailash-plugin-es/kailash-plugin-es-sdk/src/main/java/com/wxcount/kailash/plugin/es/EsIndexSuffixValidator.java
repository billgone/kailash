/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.regex.Pattern;

/**
 * ES index suffix validator (fail-fast at the acquire boundary).
 *
 * <p><b>Why validation is required</b>: the driver builds the full index name {@code
 * kg-<8hex>-<suffix>} and sends {@code PUT /<index>} over raw HTTP; the index name ends up in the
 * URL path and in the {@code indices.names} field of the ES security role. Illegal characters
 * (uppercase letters, {@code /}, {@code ?}, spaces, etc.) would make ES reject the create or open a
 * URL injection surface. The whitelist filter at the acquire boundary throws {@link
 * BadRequestException} fail-fast, so the request never reaches ES.
 *
 * <p><b>Rule</b> (ES index name rules, compatible with the kg- prefix): lowercase
 * letters/digits/hyphens/ underscores, length 1-243 ({@code kg-<8hex>-} takes 12 characters, the ES
 * index name limit is 255), and no leading hyphen/underscore (ES forbids index names starting with
 * {@code -}/{@code _}/{@code +}). Follows the "validator as a standalone class" pattern of {@code
 * MinioBucketSuffixValidator}/{@code PgIdentifierValidator}.
 *
 * <p>Static utility class: stateless and thread-safe.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class EsIndexSuffixValidator {

  /** Maximum suffix length (255 - len("kg-") - 8 - len("-") = 243). */
  static final int MAX_SUFFIX_LENGTH = 243;

  /**
   * Suffix whitelist: first character a lowercase letter/digit (no leading -/_), then lowercase
   * letters/digits/hyphens/underscores.
   */
  private static final Pattern SUFFIX_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,242}$");

  private EsIndexSuffixValidator() {

  }

  /**
   * Validates the index suffix.
   *
   * @param suffix index suffix (relative to the group prefix {@code kg-<8hex>-})
   * @param fieldName field name in the caller's context (feeds the first part of the three-part
   *     message — the translation layer passes {@code indexSuffix}, the driver's defense-in-depth
   *     passes {@code suffix}, template-name validation passes {@code templates[].name})
   * @return the original string (validation passed)
   * @throws BadRequestException invalid (null/empty/too long/illegal characters/leading hyphen or
   *     underscore)
   */
  public static String validate(String suffix, String fieldName) {
    if (suffix == null || suffix.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, fieldName + " must not be blank");
    }
    if (suffix.length() > MAX_SUFFIX_LENGTH) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + suffix
              + "' is invalid: es index suffix too long ("
              + suffix.length()
              + " > "
              + MAX_SUFFIX_LENGTH
              + "; kg-<8hex>- prefix takes 12 chars, ES index name limit 255);"
              + " shorten the suffix");
    }
    if (!SUFFIX_PATTERN.matcher(suffix).matches()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + suffix
              + "' is invalid: es index suffix must match ^[a-z0-9][a-z0-9_-]{0,242}$"
              + " (lowercase letters/digits/hyphens/underscores, must not start with"
              + " hyphen/underscore); use lowercase/digits/_/-");
    }
    return suffix;
  }
}
