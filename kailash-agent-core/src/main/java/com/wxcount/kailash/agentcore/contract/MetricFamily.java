/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import java.util.List;

public record MetricFamily(String name, MetricType type, String help, List<DataPoint> points) {

  public MetricFamily {
    points = points == null ? List.of() : List.copyOf(points);
  }
}
