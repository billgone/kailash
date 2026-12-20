/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgDump18BinaryFixtureMd5Test {

  private static final String PG_DUMP_REL = "usr/lib/postgresql/18/bin/pg_dump";

  private static final String LIBPQ_REL = "usr/lib/x86_64-linux-gnu/libpq.so.5";

  private static final String ANY_MD5_HEX = "0123456789abcdef0123456789abcdef";

  @TempDir private Path dir;

  private static String md5(Path file) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("MD5");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    try (InputStream in = Files.newInputStream(file)) {
      byte[] buffer = new byte[8192];
      int read;
      while ((read = in.read(buffer)) != -1) {
        digest.update(buffer, 0, read);
      }
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  private List<String> writeTreeAndBuildLines(String pgDumpContent, String libpqContent)
      throws IOException {
    Path bin = dir.resolve(PG_DUMP_REL);
    Path lib = dir.resolve(LIBPQ_REL);
    Files.createDirectories(bin.getParent());
    Files.createDirectories(lib.getParent());
    Files.writeString(bin, pgDumpContent, StandardCharsets.UTF_8);
    Files.writeString(lib, libpqContent, StandardCharsets.UTF_8);
    return List.of(md5(bin) + "  " + PG_DUMP_REL, md5(lib) + "  " + LIBPQ_REL);
  }

  @Test
  void matchingTree_passes() throws IOException {
    List<String> lines = writeTreeAndBuildLines("fake-pg-dump-binary", "fake-libpq");
    assertThatCode(() -> PgDump18BinaryFixture.verifyAgainstMd5sums(dir, lines))
        .doesNotThrowAnyException();
  }

  @Test
  void corruptedContent_reportsExpectedAndActual() throws IOException {
    List<String> lines = writeTreeAndBuildLines("original-bytes", "fake-libpq");

    Files.writeString(dir.resolve(PG_DUMP_REL), "flipped-bytes!!", StandardCharsets.UTF_8);

    assertThatThrownBy(() -> PgDump18BinaryFixture.verifyAgainstMd5sums(dir, lines))
        .isInstanceOf(IOException.class)
        .hasMessageContaining(PG_DUMP_REL)
        .hasMessageContaining("expected")
        .hasMessageContaining("got");
  }

  @Test
  void missingListedFile_fails() throws IOException {
    List<String> lines = writeTreeAndBuildLines("fake-pg-dump-binary", "fake-libpq");
    Files.delete(dir.resolve(PG_DUMP_REL));

    assertThatThrownBy(() -> PgDump18BinaryFixture.verifyAgainstMd5sums(dir, lines))
        .isInstanceOf(IOException.class)
        .hasMessageContaining(PG_DUMP_REL)
        .hasMessageContaining("missing");
  }

  @Test
  void malformedLine_rejected() {
    List<String> lines = List.of("deadbeef usr/lib/postgresql/18/bin/pg_dump");
    assertThatThrownBy(() -> PgDump18BinaryFixture.verifyAgainstMd5sums(dir, lines))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("malformed");
  }

  @Test
  void pathTraversal_rejected() {
    assertThatThrownBy(
            () ->
                PgDump18BinaryFixture.verifyAgainstMd5sums(dir, List.of(ANY_MD5_HEX + "  ../evil")))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("escapes");
    assertThatThrownBy(
            () ->
                PgDump18BinaryFixture.verifyAgainstMd5sums(
                    dir, List.of(ANY_MD5_HEX + "  /etc/passwd")))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("escapes");
  }
}
