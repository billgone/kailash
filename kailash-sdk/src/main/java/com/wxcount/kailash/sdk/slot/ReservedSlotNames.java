/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single-source blacklist of reserved slot credential usernames (2026-12-02 security audit M3) —
 * blocks consumer-requested credentials from colliding with infrastructure superuser/system
 * accounts or kailash's internal derived naming prefixes.
 *
 * <p>Matching is case-insensitive ({@link Locale#ROOT}); prefix matching requires the full prefix
 * segment (e.g. {@code ku_anything} is reserved, whereas {@code kuang} is allowed).
 *
 * @author kailash-sdk
 * @since 0.9.11
 */
public final class ReservedSlotNames {

  /** Reserved exact account names (all lowercase; matched case-insensitively). */
  private static final Set<String> RESERVED_NAMES =
      Set.of("root", "admin", "elastic", "postgres", "kailash", "kailash_ops", "tangka", "default");

  /** Reserved internal derived prefixes (all lowercase; matched case-insensitively). */
  private static final List<String> RESERVED_PREFIXES =
      List.of("ku_", "kr_", "kg-", "ku-", "kp-", "kg_", "kp_");

  private ReservedSlotNames() {}

  /**
   * Returns {@code true} when {@code username} matches a reserved infrastructure account name or a
   * reserved internal prefix (case-insensitive).
   *
   * @param username candidate requested credential username ({@code null} or blank returns {@code
   *     false})
   * @return {@code true} if reserved and must be rejected
   */
  public static boolean isReserved(String username) {
    if (username == null || username.isBlank()) {
      return false;
    }
    String lower = username.toLowerCase(Locale.ROOT);
    if (RESERVED_NAMES.contains(lower)) {
      return true;
    }
    for (String prefix : RESERVED_PREFIXES) {
      if (lower.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }
}
