/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;

public enum MetricType {
  COUNTER("counter"),
  GAUGE("gauge"),
  HISTOGRAM("histogram"),
  GAUGE_HISTOGRAM("gaugehistogram"),
  SUMMARY("summary"),
  INFO("info");

  private final String wireName;

  MetricType(String wireName) {
    this.wireName = wireName;
  }

  public String wireName() {
    return wireName;
  }

  public static MetricType fromWireName(String wireName) {
    for (MetricType type : values()) {
      if (type.wireName.equals(wireName)) {
        return type;
      }
    }
    throw new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "unknown metric type: "
            + wireName
            + " (expected one of counter/gauge/histogram/gaugehistogram/summary/info)");
  }
}
