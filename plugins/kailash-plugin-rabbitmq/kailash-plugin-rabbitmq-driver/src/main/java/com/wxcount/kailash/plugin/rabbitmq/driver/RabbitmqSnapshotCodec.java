/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

public final class RabbitmqSnapshotCodec {

  private static final ObjectMapper MAPPER =
      new ObjectMapper()
          .rebuild()
          .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
          .build();

  private RabbitmqSnapshotCodec() {}

  public static byte[] encode(RabbitmqSnapshot snap) {
    return MAPPER.writeValueAsBytes(snap);
  }

  public static RabbitmqSnapshot decode(byte[] payload) {
    return MAPPER.readValue(payload, RabbitmqSnapshot.class);
  }
}
