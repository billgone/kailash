/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class KailashItMetaDb {

  private static final Path DB_FILE =
      Path.of(
          "target/kailash-it/kailash-" + System.getProperty("surefire.forkNumber", "1") + ".db");

  public static void deleteDatabaseFiles() {
    for (String suffix : new String[] {"", "-wal", "-shm"}) {
      try {
        Files.deleteIfExists(Path.of(DB_FILE + suffix));
      } catch (IOException e) {
        throw new InternalErrorException(
            SystemErrorCode.IO_ERROR, "failed to delete IT meta db file: " + DB_FILE + suffix, e);
      }
    }
    Path parent = DB_FILE.getParent();
    if (parent == null) {

      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "IT meta db path has no parent directory: " + DB_FILE);
    }
    try {
      Files.createDirectories(parent);
    } catch (IOException e) {
      throw new InternalErrorException(
          SystemErrorCode.IO_ERROR, "failed to create IT meta db dir", e);
    }
  }

  private KailashItMetaDb() {}
}
