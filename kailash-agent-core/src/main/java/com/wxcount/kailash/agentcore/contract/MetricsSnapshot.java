/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import java.util.List;

public record MetricsSnapshot(int schemaVersion, List<MetricFamily> families) {

  public MetricsSnapshot {
    families = families == null ? List.of() : List.copyOf(families);
  }
}
