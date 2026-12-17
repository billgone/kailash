/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;

public class FileSystemSnapshotStore implements SnapshotStore {

  private static final Pattern LEGAL_REF = Pattern.compile("[a-zA-Z0-9-]+");
  private static final String SUFFIX = ".snap";
  private static final String TMP_INFIX = ".snap.tmp-";

  private final Path dir;
  private final long maxBytes;

  public FileSystemSnapshotStore(Path dir, long maxBytes) {
    this.dir = dir;
    this.maxBytes = maxBytes;
  }

  public Path dir() {
    return dir;
  }

  public static String suffix() {
    return SUFFIX;
  }

  public static String tmpInfix() {
    return TMP_INFIX;
  }

  @Override
  public void save(String snapshotRef, byte[] payload) {
    validateRef(snapshotRef);
    if (payload.length > maxBytes) {
      throw new SnapshotStoreException(
          "snapshot payload too large: "
              + payload.length
              + " bytes > agent.snapshot.max-bytes="
              + maxBytes
              + ", ref="
              + snapshotRef);
    }
    try {
      Files.createDirectories(dir);
      Path target = dir.resolve(snapshotRef + SUFFIX);
      Path tmp = dir.resolve(snapshotRef + TMP_INFIX + UUID.randomUUID());

      try (FileChannel ch =
          FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
        ByteBuffer buf = ByteBuffer.wrap(payload);
        while (buf.hasRemaining()) {
          ch.write(buf);
        }
        ch.force(true);
      }
      Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new SnapshotStoreException("snapshot payload save failed, ref=" + snapshotRef, e);
    }
  }

  @Override
  public byte[] load(String snapshotRef) {
    validateRef(snapshotRef);
    try {
      return Files.readAllBytes(dir.resolve(snapshotRef + SUFFIX));
    } catch (NoSuchFileException e) {
      throw new SnapshotNotFoundException(snapshotRef);
    } catch (IOException e) {
      throw new SnapshotStoreException("snapshot payload load failed, ref=" + snapshotRef, e);
    }
  }

  @Override
  public void delete(String snapshotRef) {
    validateRef(snapshotRef);
    try {
      Files.deleteIfExists(dir.resolve(snapshotRef + SUFFIX));
    } catch (IOException e) {
      throw new SnapshotStoreException("snapshot payload delete failed, ref=" + snapshotRef, e);
    }
  }

  @Override
  public long size(String snapshotRef) {
    validateRef(snapshotRef);
    try {
      return Files.size(dir.resolve(snapshotRef + SUFFIX));
    } catch (NoSuchFileException e) {
      throw new SnapshotNotFoundException(snapshotRef);
    } catch (IOException e) {
      throw new SnapshotStoreException("snapshot payload size failed, ref=" + snapshotRef, e);
    }
  }

  private static void validateRef(String snapshotRef) {
    if (snapshotRef == null || !LEGAL_REF.matcher(snapshotRef).matches()) {
      throw new SnapshotStoreException(
          "illegal snapshotRef (only [a-zA-Z0-9-] allowed): " + snapshotRef);
    }
  }
}
