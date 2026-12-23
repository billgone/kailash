/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Random name deriver for slot resource names (kg-<8hex>[-suffix], design 2026-08-28 §3.2).
 *
 * <p>Candidates are the 4 non-overlapping 8-character windows of the slotId after stripping non-hex
 * characters (padded to 32 with random UUID hex when shorter); each window goes through a collision
 * scan via existsFn, and the first collision-free one wins; all 4 windows colliding →
 * SystemException. Pure and stateless; the caller must already hold its own driver's serial lock
 * (atomicity of "scan + claim" — the existsFn catalog lookup and the caller's claim must live in
 * the same critical section). PG since 2026-12-23 claims by executing CREATE SCHEMA and retrying on
 * 42P06 (duplicate schema) instead — its existsFn is a pure in-memory tried-set (no DB probing).
 *
 * <p>Name shapes: the hyphen variant (es/minio/mysql). The pg schema uses the underscore variant
 * (PG unquoted identifiers cannot contain hyphens); the pg driver applies {@code
 * derive(...).replace('-', '_')} itself and then runs PgIdentifierValidator.
 */
public final class SlotNameDeriver {

  /** Group prefix (kailash group marker). */
  public static final String GROUP_PREFIX = "kg-";

  /**
   * Underscore-variant prefix (for hyphen-forbidden cases such as PG, obtained by the caller via
   * {@code derive(...).replace('-', '_')}; the hex segment position is unchanged).
   */
  private static final String UNDERSCORE_PREFIX = "kg_";

  /** Length of the hex segment. */
  public static final int HEX_LENGTH = 8;

  /** Number of candidate windows (the slotId's 32 hex characters feed exactly 4 windows). */
  private static final int WINDOWS = 4;

  private SlotNameDeriver() {}

  /**
   * Derives a resource name.
   *
   * @param slotId the slot ID (source of the hex pool, usually {@code "slot-"+UUID})
   * @param suffix optional suffix ({@code null}/empty → plain {@code kg-<8hex>}); the caller has
   *     already validated the suffix
   * @param existsFn collision probe (true = the candidate already exists, move on to the next
   *     window)
   * @return the first collision-free {@code kg-<8hex>[-suffix]}
   * @throws SystemException all 4 windows collided
   */
  public static String derive(String slotId, String suffix, Predicate<String> existsFn) {
    return allocateHex(slotId, suffix, existsFn);
  }

  /**
   * Extracts the 8hex segment from a derived full name ({@code kg-<hex>[-suffix]} → {@code <hex>}).
   *
   * <p>Valid input = a product of {@link #derive} or its equal-length prefix-swapped variant:
   * {@code kg-}/{@code kg_} prefix + 8 hex (+ optional suffix), total length at least 11 characters
   * (3 prefix + 8 hex). Non-derived names (wrong prefix, too short, {@code null}) always throw
   * {@link BadRequestException} immediately — never a silent mis-truncation.
   *
   * @param derivedName the derived full name (starting with {@link #GROUP_PREFIX} or the underscore
   *     variant)
   * @return the 8hex segment of the name
   * @throws BadRequestException the prefix is not {@code kg-}/{@code kg_}, the total length is
   *     under 11, or the input is {@code null} ({@code sys.invalid_argument}; the message carries
   *     the actual input)
   */
  public static String hexOf(String derivedName) {
    if (derivedName == null
        || !(derivedName.startsWith(GROUP_PREFIX) || derivedName.startsWith(UNDERSCORE_PREFIX))
        || derivedName.length() < GROUP_PREFIX.length() + HEX_LENGTH) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "hexOf expects a derived slot name (kg-/kg_ + 8hex, total >= "
              + (GROUP_PREFIX.length() + HEX_LENGTH)
              + " chars), got: "
              + derivedName);
    }
    return derivedName.substring(GROUP_PREFIX.length(), GROUP_PREFIX.length() + HEX_LENGTH);
  }

  private static String allocateHex(String slotId, String suffix, Predicate<String> existsFn) {
    StringBuilder hexPool = new StringBuilder(stripToHex(slotId));
    while (hexPool.length() < WINDOWS * HEX_LENGTH) {
      hexPool.append(UUID.randomUUID().toString().replace("-", ""));
    }
    for (int window = 0; window < WINDOWS; window++) {
      String hex = hexPool.substring(window * HEX_LENGTH, (window + 1) * HEX_LENGTH);
      String candidate =
          suffix == null || suffix.isEmpty()
              ? GROUP_PREFIX + hex
              : GROUP_PREFIX + hex + "-" + suffix;
      if (!existsFn.test(candidate)) {
        return candidate;
      }
    }
    throw new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "8hex allocation failed: all 4 candidate windows for slotId=" + slotId + " collided");
  }

  /**
   * Strips non-hex characters from the string (uppercase hex folded to lowercase; aligned with the
   * minio driver's existing implementation).
   */
  private static String stripToHex(String value) {
    StringBuilder sb = new StringBuilder(value.length());
    for (char c : value.toCharArray()) {
      if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')) {
        sb.append(c);
      } else if (c >= 'A' && c <= 'F') {
        sb.append(Character.toLowerCase(c));
      }
    }
    return sb.toString();
  }
}
