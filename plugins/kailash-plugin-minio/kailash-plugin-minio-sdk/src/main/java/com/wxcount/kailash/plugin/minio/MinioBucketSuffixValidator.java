/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.regex.Pattern;

/**
 * MinIO bucket suffix validator (fail-fast at the acquire boundary).
 *
 * <p>Rules: lowercase letters/digits/hyphens, length 1-51 ({@code kg-<8hex>-} takes 12 characters,
 * the S3 limit is 63), and it must not start or end with a hyphen. Follows the {@code
 * PgIdentifierValidator} pattern of a standalone validator class.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class MinioBucketSuffixValidator {

  /** Maximum suffix length (63 - len("kg-") - 8 - len("-") = 51). */
  static final int MAX_SUFFIX_LENGTH = 51;

  private static final Pattern SUFFIX_PATTERN =
      Pattern.compile("^[a-z0-9]([a-z0-9-]{0,49}[a-z0-9])?$");

  private MinioBucketSuffixValidator() {

  }

  /**
   * Validates the bucket suffix.
   *
   * @param suffix the bucket suffix (relative to the group prefix)
   * @param fieldName field name in the caller's context (feeds the first part of the three-part
   *     message — the translation layer passes {@code bucket}, the driver's defense-in-depth passes
   *     {@code resourceName})
   * @return the original string (validation passed)
   * @throws BadRequestException if invalid (null, empty, too long, illegal characters, or a
   *     leading/trailing hyphen)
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
              + "' is invalid: minio bucket suffix too long ("
              + suffix.length()
              + " > "
              + MAX_SUFFIX_LENGTH
              + "; kg-<8hex>- prefix takes 12 chars, S3 limit is 63);"
              + " shorten the suffix");
    }
    if (!SUFFIX_PATTERN.matcher(suffix).matches()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          fieldName
              + " '"
              + suffix
              + "' is invalid: minio bucket suffix must match ^[a-z][a-z0-9-]{0,50}$"
              + " (lowercase letters/digits/hyphens, must not start/end with a hyphen);"
              + " use lowercase/digits/hyphens");
    }
    return suffix;
  }
}
