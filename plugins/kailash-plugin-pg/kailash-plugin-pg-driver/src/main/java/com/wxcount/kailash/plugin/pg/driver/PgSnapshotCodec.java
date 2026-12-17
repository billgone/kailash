/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public final class PgSnapshotCodec {

  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  private PgSnapshotCodec() {}

  public static byte[] encode(PgSnapshot snap) {
    return MAPPER.writeValueAsBytes(snap);
  }

  public static PgSnapshot decode(byte[] payload) {
    return MAPPER.readValue(payload, PgSnapshot.class);
  }
}
