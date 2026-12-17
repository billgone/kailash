/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import java.util.Map;
import tools.jackson.databind.ObjectMapper;

public final class MinioSnapshotCodec {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private MinioSnapshotCodec() {}

  public static byte[] encode(String bucket, Map<String, MinioObjectSnapshot> objects) {
    return MAPPER.writeValueAsBytes(new Decoded(bucket, objects));
  }

  public static Decoded decode(byte[] payload) {
    return MAPPER.readValue(payload, Decoded.class);
  }

  public record Decoded(String bucket, Map<String, MinioObjectSnapshot> objects) {}
}
