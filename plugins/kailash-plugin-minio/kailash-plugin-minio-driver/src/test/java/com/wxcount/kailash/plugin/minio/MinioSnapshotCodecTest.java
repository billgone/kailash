/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.plugin.minio.driver.MinioObjectSnapshot;
import com.wxcount.kailash.plugin.minio.driver.MinioSnapshotCodec;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioSnapshotCodecTest {

  private static final String BUCKET = "kg-abcd1234-main";

  @Test
  void roundtrip_multiObject_keyCharsetAndFidelity() {
    byte[] binary = {0, 1, (byte) 0xFF, 10, 'k', 'a', 'i', 'l', 'a', 's', 'h'};
    Map<String, MinioObjectSnapshot> objects =
        Map.of(
            "dir/sub/a.txt",
                new MinioObjectSnapshot(
                    "hello".getBytes(StandardCharsets.UTF_8), "text/plain", null, null),
            "café répertoire/fichier name.bin",
                new MinioObjectSnapshot(binary, "application/x-custom", null, null));

    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(MinioSnapshotCodec.encode(BUCKET, objects));

    assertThat(back.bucket()).isEqualTo(BUCKET);
    assertThat(back.objects()).hasSize(2);
    MinioObjectSnapshot txt = back.objects().get("dir/sub/a.txt");
    assertThat(txt.contentType()).isEqualTo("text/plain");
    assertThat(txt.content()).isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
    MinioObjectSnapshot bin = back.objects().get("café répertoire/fichier name.bin");
    assertThat(bin.contentType()).isEqualTo("application/x-custom");
    assertThat(bin.content()).containsExactly(binary);
  }

  @Test
  void roundtrip_userMetadataAndTags_fidelityAndEmptyNormalization() {
    Map<String, MinioObjectSnapshot> objects =
        Map.of(
            "meta/full",
                new MinioObjectSnapshot(
                    new byte[] {1},
                    "application/x-custom",
                    Map.of("owner", "kailash-it", "env", "it"),
                    Map.of("team", "qa")),
            "meta/empty",
                new MinioObjectSnapshot(new byte[] {2}, "text/plain", Map.of(), Map.of()));

    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(MinioSnapshotCodec.encode(BUCKET, objects));

    MinioObjectSnapshot full = back.objects().get("meta/full");
    assertThat(full.userMetadata())
        .containsExactlyInAnyOrderEntriesOf(Map.of("owner", "kailash-it", "env", "it"));
    assertThat(full.tags()).containsExactlyEntriesOf(Map.of("team", "qa"));

    MinioObjectSnapshot empty = back.objects().get("meta/empty");
    assertThat(empty.userMetadata()).isNull();
    assertThat(empty.tags()).isNull();
  }

  @Test
  void decode_legacyPayloadWithoutMetadataFields_yieldsNull() {

    String legacyJson =
        "{\"bucket\":\""
            + BUCKET
            + "\",\"objects\":{\"legacy/a.txt\":"
            + "{\"content\":\"aGVsbG8=\",\"contentType\":\"text/plain\"}}}";

    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(legacyJson.getBytes(StandardCharsets.UTF_8));

    assertThat(back.bucket()).isEqualTo(BUCKET);
    MinioObjectSnapshot legacy = back.objects().get("legacy/a.txt");
    assertThat(legacy.content()).isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
    assertThat(legacy.contentType()).isEqualTo("text/plain");
    assertThat(legacy.userMetadata())
        .as("legacy payload has no metadata field → decode null, restore skips write-back")
        .isNull();
    assertThat(legacy.tags())
        .as("legacy payload has no tags field → decode null, restore skips write-back")
        .isNull();
  }

  @Test
  void roundtrip_zeroByteContent() {
    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(
            MinioSnapshotCodec.encode(
                BUCKET,
                Map.of(
                    "empty/obj", new MinioObjectSnapshot(new byte[0], "text/plain", null, null))));

    assertThat(back.objects().get("empty/obj").content()).isNotNull().isEmpty();
  }

  @Test
  void roundtrip_nullContentType() {
    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(
            MinioSnapshotCodec.encode(
                BUCKET,
                Map.of(
                    "noct/obj", new MinioObjectSnapshot(new byte[] {1, 2, 3}, null, null, null))));

    assertThat(back.objects().get("noct/obj").contentType()).isNull();
    assertThat(back.objects().get("noct/obj").content()).isEqualTo(new byte[] {1, 2, 3});
  }

  @Test
  void roundtrip_emptyObjects() {
    MinioSnapshotCodec.Decoded back =
        MinioSnapshotCodec.decode(MinioSnapshotCodec.encode(BUCKET, Map.of()));

    assertThat(back.bucket()).isEqualTo(BUCKET);
    assertThat(back.objects()).isNotNull().isEmpty();
  }

  @Test
  void decode_garbagePayload_failFast() {
    assertThatThrownBy(() -> MinioSnapshotCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
