/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import java.util.List;

/**
 * Simple wildcard matching for resource versions
 * (kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.3).
 *
 * <p>Semantics (fixed): "8" matches exactly; "8.*" is a dot-inclusive prefix match (matches
 * "8.0"/"8.4.7", does not match the bare "8" — list ["8", "8.*"] to accept both). Empty lists are
 * handled separately by the engine layer (no version concept); this class assigns no meaning to an
 * empty list.
 */
public final class VersionMatcher {

  private VersionMatcher() {}

  /**
   * @param patterns the driver-declared supported list (entries must not be null/blank)
   * @param version the spec.version ({@code null} = the plugin's default version, always matches)
   * @throws BadRequestException a pattern is null/blank ({@code sys.invalid_argument} — invalid
   *     driver-declared metadata)
   */

  @SuppressWarnings("PMD.SimplifyBooleanReturns")
  public static boolean matches(List<String> patterns, String version) {
    for (String p : patterns) {
      if (p == null || p.isBlank()) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT,
            "supportedVersions pattern must not be blank: " + patterns);
      }
    }
    if (version == null) {
      return true;
    }
    return patterns.stream()
        .anyMatch(
            p ->
                p.endsWith(".*")
                    ? version.startsWith(p.substring(0, p.length() - 1))
                    : p.equals(version));
  }
}
