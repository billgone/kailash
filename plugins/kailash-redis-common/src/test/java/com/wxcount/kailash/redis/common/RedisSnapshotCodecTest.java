/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisSnapshotCodecTest {

  @Test
  void roundtrip_utf8KeyFidelity() {
    Map<String, KeySnapshot> entries =
        Map.of(
            "key-clé-🌲", new KeySnapshot(new byte[] {0, 1, (byte) 0xFF, 10}, 5000L),
            "⌘-ctrl", new KeySnapshot(new byte[0], -1L));

    Map<String, KeySnapshot> back = RedisSnapshotCodec.decode(RedisSnapshotCodec.encode(entries));

    assertThat(back).hasSize(2);
    assertThat(back.get("key-clé-🌲").dump()).isEqualTo(new byte[] {0, 1, (byte) 0xFF, 10});
    assertThat(back.get("key-clé-🌲").ttlMillis()).isEqualTo(5000L);
    assertThat(back.get("⌘-ctrl").dump()).isEmpty();
    assertThat(back.get("⌘-ctrl").ttlMillis()).isEqualTo(-1L);
  }

  @Test
  void roundtrip_empty() {
    assertThat(RedisSnapshotCodec.decode(RedisSnapshotCodec.encode(Map.of()))).isEmpty();
  }

  @Test
  void roundtrip_preservesEntryOrder() {
    Map<String, KeySnapshot> ordered = new LinkedHashMap<>();
    ordered.put("k-1", new KeySnapshot(new byte[] {1}, -1L));
    ordered.put("k-2", new KeySnapshot(new byte[] {2}, 100L));
    ordered.put("k-3", new KeySnapshot(new byte[] {3}, -1L));

    Map<String, KeySnapshot> back = RedisSnapshotCodec.decode(RedisSnapshotCodec.encode(ordered));

    assertThat(back.keySet()).containsExactly("k-1", "k-2", "k-3");
  }

  @Test
  void decode_garbagePayload_failFast() {
    assertThatThrownBy(() -> RedisSnapshotCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
