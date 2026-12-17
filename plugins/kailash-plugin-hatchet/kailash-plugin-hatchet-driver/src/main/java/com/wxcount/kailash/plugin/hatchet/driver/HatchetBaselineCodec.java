/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import tools.jackson.databind.ObjectMapper;

public final class HatchetBaselineCodec {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private HatchetBaselineCodec() {}

  public static byte[] encode(HatchetBaseline baseline) {
    return MAPPER.writeValueAsBytes(baseline);
  }

  public static HatchetBaseline decode(byte[] payload) {
    return MAPPER.readValue(payload, HatchetBaseline.class);
  }
}
