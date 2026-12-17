/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

public final class RedisSnapshotCodec {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  record Entry(String keyBase64, String dumpBase64, long ttlMillis) {}

  record Payload(List<Entry> entries) {}

  private RedisSnapshotCodec() {}

  public static byte[] encode(Map<String, KeySnapshot> entries) {
    List<Entry> list = new ArrayList<>(entries.size());
    for (Map.Entry<String, KeySnapshot> e : entries.entrySet()) {
      list.add(
          new Entry(
              Base64.getEncoder().encodeToString(e.getKey().getBytes(StandardCharsets.UTF_8)),
              Base64.getEncoder().encodeToString(e.getValue().dump()),
              e.getValue().ttlMillis()));
    }
    return MAPPER.writeValueAsBytes(new Payload(list));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public static Map<String, KeySnapshot> decode(byte[] payload) {
    Payload decoded = MAPPER.readValue(payload, Payload.class);
    Map<String, KeySnapshot> out = new LinkedHashMap<>(decoded.entries().size());
    for (Entry e : decoded.entries()) {
      out.put(
          new String(Base64.getDecoder().decode(e.keyBase64()), StandardCharsets.UTF_8),
          new KeySnapshot(Base64.getDecoder().decode(e.dumpBase64()), e.ttlMillis()));
    }
    return out;
  }
}
