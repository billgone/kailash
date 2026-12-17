/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer-facing {@link DemoSlotSpec} to the new engine↔driver contract
 * parameters (privileged-execution consolidation design, 2026-10-11, §2.2) — demo has no suffix and
 * no privilege switch, so the shell parameters only carry base-class fields; the content (entries)
 * goes into {@link DemoSeedPayload}.
 */
public final class DemoSpecTranslator {
  private DemoSpecTranslator() {}

  /**
   * Shell parameter translation: no suffix, no privilege switch; base-class shell fields pass
   * through.
   */
  public static ShellSpec toShellSpec(DemoSlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Content translation: non-empty entries go into {@link DemoSeedPayload}; an empty seed returns
   * {@code null}.
   */
  public static DemoSeedPayload toSeedPayload(DemoSlotSpec spec) {
    if (spec.seed() == null || spec.seed().isEmpty()) {
      return null;
    }
    return new DemoSeedPayload(spec.seed().entries());
  }
}
