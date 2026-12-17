/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemSnapshotStoreTest {

  private static final byte[] PAYLOAD = "snapshot-payload".getBytes(StandardCharsets.UTF_8);

  @TempDir Path tempDir;

  private FileSystemSnapshotStore store;

  @BeforeEach
  void setUp() {
    store = new FileSystemSnapshotStore(tempDir, 1024);
  }

  @Test
  void saveLoadDeleteSizeRoundTrip() {
    store.save("ref-1", PAYLOAD);

    assertThat(store.dir()).isEqualTo(tempDir);
    assertThat(Files.exists(tempDir.resolve("ref-1.snap"))).isTrue();
    assertThat(tempDir.resolve("ref-1.snap").toFile().list()).isNull();
    assertThat(store.load("ref-1")).isEqualTo(PAYLOAD);
    assertThat(store.size("ref-1")).isEqualTo(PAYLOAD.length);

    store.delete("ref-1");

    assertThat(Files.exists(tempDir.resolve("ref-1.snap"))).isFalse();

    org.assertj.core.api.Assertions.assertThatCode(() -> store.delete("ref-1"))
        .doesNotThrowAnyException();
  }

  @Test
  void illegalRefRejectedBeforeAnyIo() {
    assertThatThrownBy(() -> store.save("../escape", PAYLOAD))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("illegal snapshotRef");
    assertThatThrownBy(() -> store.load(null))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("illegal snapshotRef");
    assertThatThrownBy(() -> store.delete("ref with space"))
        .isInstanceOf(SnapshotStoreException.class);
    assertThatThrownBy(() -> store.size("ref/slash")).isInstanceOf(SnapshotStoreException.class);

    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  void oversizePayloadRejected() {
    byte[] big = new byte[2048];

    assertThatThrownBy(() -> store.save("ref-big", big))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("snapshot payload too large");
    assertThat(Files.exists(tempDir.resolve("ref-big.snap"))).isFalse();
  }

  @Test
  void missingSnapshotThrowsSnapshotNotFound() {
    assertThatThrownBy(() -> store.load("no-such-ref"))
        .isInstanceOf(SnapshotNotFoundException.class);
    assertThatThrownBy(() -> store.size("no-such-ref"))
        .isInstanceOf(SnapshotNotFoundException.class);
  }

  @Test
  void saveIoFailureWrapsStoreException() throws Exception {
    Path blocker = tempDir.resolve("blocker");
    Files.write(blocker, "file".getBytes(StandardCharsets.UTF_8));
    FileSystemSnapshotStore blocked = new FileSystemSnapshotStore(blocker, 1024);

    assertThatThrownBy(() -> blocked.save("ref-1", PAYLOAD))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("snapshot payload save failed");
  }

  @Test
  void loadIoFailureWrapsStoreException() throws Exception {

    Files.createDirectory(tempDir.resolve("ref-1.snap"));

    assertThatThrownBy(() -> store.load("ref-1"))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("snapshot payload load failed");
  }

  @Test
  void deleteIoFailureWrapsStoreException() throws Exception {

    Path orphan = tempDir.resolve("ref-2.snap");
    Files.createDirectory(orphan);
    Files.write(orphan.resolve("child"), "x".getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> store.delete("ref-2"))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("snapshot payload delete failed");
  }
}
