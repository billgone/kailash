/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.NullNode;

public final class EsSnapshotCodec {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private EsSnapshotCodec() {}

  public static byte[] encode(EsSnapshotBundle bundle) {
    return MAPPER.writeValueAsBytes(bundle);
  }

  public static EsSnapshotBundle decode(byte[] payload) {
    EsSnapshotBundle bundle = MAPPER.readValue(payload, EsSnapshotBundle.class);
    if (bundle.indexConfig() instanceof NullNode) {
      return new EsSnapshotBundle(bundle.slotId(), null, bundle.docs());
    }
    return bundle;
  }
}
