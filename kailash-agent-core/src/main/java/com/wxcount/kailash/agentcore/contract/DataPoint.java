/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record DataPoint(
    Map<String, String> labels,
    Double value,
    Long count,
    Double sum,
    List<Bucket> buckets,
    List<Quantile> quantiles) {

  public DataPoint {
    labels =
        (labels == null || labels.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(labels));
    buckets = buckets == null ? List.of() : List.copyOf(buckets);
    quantiles = quantiles == null ? List.of() : List.copyOf(quantiles);
  }
}
