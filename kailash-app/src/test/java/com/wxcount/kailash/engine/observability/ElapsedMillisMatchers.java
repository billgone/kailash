/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import org.mockito.ArgumentMatchers;

public final class ElapsedMillisMatchers {

  private static final long MAX_PHASE_MILLIS = 60_000L;

  private ElapsedMillisMatchers() {}

  public static long elapsedPhaseMillis() {
    return ArgumentMatchers.longThat(millis -> millis >= 0 && millis < MAX_PHASE_MILLIS);
  }

  public static long elapsedPhaseMillisAtLeast(long minMillis) {
    return ArgumentMatchers.longThat(millis -> millis >= minMillis && millis < MAX_PHASE_MILLIS);
  }
}
