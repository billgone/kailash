/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import java.util.List;

public final class TwoPhaseSequence {

  private TwoPhaseSequence() {}

  public static final List<String> ACQUIRE_PROVISION =
      List.of("acquire:ShellRequest", "provision:SeedRequest");

  public static final List<String> RESTORE_SAME_PAIR =
      List.of("restoreSameNamespace:ShellRequest", "restoreSameNamespace:SeedRequest");

  public static final List<String> ACQUIRE_WITH_SNAPSHOT_COMPOSITION =
      List.of(
          "acquire:ShellRequest",
          "restoreCrossNamespace:ShellRequest",
          "restoreCrossNamespace:SeedRequest",
          "provision:SeedRequest");
}
