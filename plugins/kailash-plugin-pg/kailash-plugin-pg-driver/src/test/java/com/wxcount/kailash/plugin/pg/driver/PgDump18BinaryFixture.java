/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class PgDump18BinaryFixture {

  private static final String PGDG_POOL =
      "https://apt.postgresql.org/pub/repos/apt/pool/main/p/postgresql-18/";

  private static final String CLIENT_MAJOR = "18";

  private static final String VARIANT_MARKER = ".pgdg-variant";

  private static final String UNPACKED_BINARY = "usr/lib/postgresql/18/bin/pg_dump";

  private static final String UNPACKED_LIB_DIR = "usr/lib/x86_64-linux-gnu";

  private static final String WRAPPER_NAME = "pg-dump-18.sh";

  private static final String MD5SUMS_CONTROL_FILE = "md5sums";

  private static final Pattern MD5SUMS_LINE = Pattern.compile("([0-9a-fA-F]{32})  (.+)");

  private static final int DOWNLOAD_TIMEOUT_MS = 120_000;

  private static volatile String wrapperPath;

  private PgDump18BinaryFixture() {}

  public static synchronized String bootstrap() {
    if (wrapperPath != null) {
      return wrapperPath;
    }
    Path dir = toolsDir().resolve("pg-client-18");
    Path realBinary = dir.resolve(UNPACKED_BINARY);
    Path wrapper = dir.resolve(WRAPPER_NAME);
    Path variantMarker = dir.resolve(VARIANT_MARKER);
    try {
      String variant = detectVariant();
      boolean variantMatches =
          Files.isRegularFile(variantMarker)
              && variant.equals(Files.readString(variantMarker).trim());
      if (!Files.isRegularFile(realBinary) || !variantMatches) {
        downloadAndUnpack(dir, variant);
        Files.writeString(variantMarker, variant + "\n");
      }
      if (!Files.isRegularFile(wrapper)) {
        writeWrapper(wrapper, dir);
      }
    } catch (IOException | InterruptedException e) {
      if (e instanceof InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
      throw new IllegalStateException(
          "[pg-dump-18-fixture] bootstrap failed: "
              + e.getMessage()
              + " — manual fix: list "
              + PGDG_POOL
              + ", download the libpq5/postgresql-client-18 debs for this host's PGDG variant "
              + "(Debian 12 → pgdg12, Ubuntu 24.04 → pgdg24.04) and unpack with 'dpkg-deb -x <deb> "
              + dir.toAbsolutePath()
              + "'",
          e);
    }
    wrapperPath = wrapper.toAbsolutePath().toString();
    return wrapperPath;
  }

  private static Path toolsDir() {
    Path cwd = Path.of("").toAbsolutePath();
    for (Path dir = cwd; dir != null; dir = dir.getParent()) {
      if (Files.exists(dir.resolve(".git"))) {
        return dir.resolve("tools");
      }
    }
    throw new IllegalStateException(
        "[pg-dump-18-fixture] repo root not found from " + cwd + " (no .git ancestor)");
  }

  private static String detectVariant() throws IOException {
    Map<String, String> values = new HashMap<>();
    for (String line : Files.readAllLines(Path.of("/etc/os-release"))) {
      int eq = line.indexOf('=');
      if (eq <= 0) {
        continue;
      }
      String key = line.substring(0, eq).trim();
      String value = line.substring(eq + 1).trim();
      if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
        value = value.substring(1, value.length() - 1);
      }
      values.put(key, value);
    }
    String id = values.getOrDefault("ID", "");
    String version = values.getOrDefault("VERSION_ID", "");
    if ("debian".equals(id)) {
      switch (version) {
        case "12" -> {
          return "pgdg12";
        }
        case "13" -> {
          return "pgdg13";
        }
        case "14" -> {
          return "pgdg14";
        }
        default -> {}
      }
    } else if ("ubuntu".equals(id)) {
      switch (version) {
        case "22.04" -> {
          return "pgdg22.04";
        }
        case "24.04" -> {
          return "pgdg24.04";
        }
        case "26.04" -> {
          return "pgdg26.04";
        }
        default -> {}
      }
    }
    throw new IOException(
        "unsupported host OS for PGDG pg_dump fixture: ID=" + id + ", VERSION_ID=" + version);
  }

  private static void downloadAndUnpack(Path dir, String variant)
      throws IOException, InterruptedException {
    String[] debs = resolveLatestDebs(variant);
    Files.createDirectories(dir);
    for (String debName : debs) {
      Path deb = download(dir, debName);
      unpack(dir, deb);
      verifyDebContent(dir, deb);
    }
  }

  private static String[] resolveLatestDebs(String variant) throws IOException {
    String listing = fetchText(PGDG_POOL);
    String libpq = pickLatest(listing, "libpq5", variant);
    String client = pickLatest(listing, "postgresql-client-18", variant);
    if (libpq == null || client == null) {
      throw new IOException(
          "no stable "
              + variant
              + " build in PGDG pool listing for "
              + (libpq == null ? "libpq5" : "postgresql-client-18")
              + " (client major "
              + CLIENT_MAJOR
              + ") — pool layout or variant naming changed? inspect "
              + PGDG_POOL);
    }
    return new String[] {libpq, client};
  }

  private static String pickLatest(String listing, String pkg, String variant) {
    Pattern pattern =
        Pattern.compile(
            "\\b(libpq5|postgresql-client-18)_"
                + CLIENT_MAJOR
                + "\\.(\\d+)-(\\d+)\\."
                + Pattern.quote(variant)
                + "\\+(\\d+)_amd64\\.deb");
    Matcher matcher = pattern.matcher(listing);
    String best = null;
    int[] bestVersion = null;
    while (matcher.find()) {
      if (!matcher.group(1).equals(pkg)) {
        continue;
      }
      int[] version = {
        Integer.parseInt(matcher.group(2)),
        Integer.parseInt(matcher.group(3)),
        Integer.parseInt(matcher.group(4)),
      };
      if (bestVersion == null || compareVersions(version, bestVersion) > 0) {
        bestVersion = version;
        best = matcher.group(0);
      }
    }
    return best;
  }

  private static int compareVersions(int[] a, int[] b) {
    for (int i = 0; i < a.length; i++) {
      if (a[i] != b[i]) {
        return Integer.compare(a[i], b[i]);
      }
    }
    return 0;
  }

  private static String fetchText(String url) throws IOException {
    try {
      return readUrl(url, null);
    } catch (IOException direct) {
      String httpProxy = System.getenv("HTTP_PROXY");
      if (httpProxy == null || httpProxy.isBlank()) {
        throw direct;
      }
      URI uri = URI.create(httpProxy);
      return readUrl(
          url, new Proxy(Proxy.Type.HTTP, new InetSocketAddress(uri.getHost(), uri.getPort())));
    }
  }

  private static String readUrl(String url, Proxy proxy) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) new URL(url).openConnection(proxy == null ? Proxy.NO_PROXY : proxy);
    connection.setConnectTimeout(30_000);
    connection.setReadTimeout(60_000);
    int code = connection.getResponseCode();
    if (code != HttpURLConnection.HTTP_OK) {
      throw new IOException(
          "HTTP " + code + " for " + url + (proxy == null ? " (direct)" : " (via proxy)"));
    }
    try (InputStream in = connection.getInputStream()) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } finally {
      connection.disconnect();
    }
  }

  private static Path download(Path dir, String debName) throws IOException {
    Path target = dir.resolve(debName);
    if (Files.isRegularFile(target) && Files.size(target) > 0) {
      return target;
    }
    String url = PGDG_POOL + debName;
    try {
      downloadTo(url, target, null);
    } catch (IOException direct) {
      String httpProxy = System.getenv("HTTP_PROXY");
      if (httpProxy == null || httpProxy.isBlank()) {
        throw direct;
      }
      URI uri = URI.create(httpProxy);
      downloadTo(
          url,
          target,
          new Proxy(Proxy.Type.HTTP, new InetSocketAddress(uri.getHost(), uri.getPort())));
    }
    return target;
  }

  private static void downloadTo(String url, Path target, Proxy proxy) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) new URL(url).openConnection(proxy == null ? Proxy.NO_PROXY : proxy);
    connection.setConnectTimeout(30_000);
    connection.setReadTimeout(DOWNLOAD_TIMEOUT_MS);
    int code = connection.getResponseCode();
    if (code != HttpURLConnection.HTTP_OK) {
      throw new IOException(
          "HTTP " + code + " for " + url + (proxy == null ? " (direct)" : " (via proxy)"));
    }
    try (InputStream in = connection.getInputStream()) {
      Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } finally {
      connection.disconnect();
    }
  }

  private static void unpack(Path dir, Path deb) throws IOException, InterruptedException {
    runDpkgDeb(List.of("-x", deb.toString(), dir.toString()), deb, "unpack");
  }

  private static void runDpkgDeb(List<String> args, Path deb, String purpose)
      throws IOException, InterruptedException {
    Path dpkgDeb = Path.of("/usr/bin/dpkg-deb");
    if (!Files.isExecutable(dpkgDeb)) {
      throw new IOException(
          "dpkg-deb not available at /usr/bin/dpkg-deb (needed to "
              + purpose
              + " "
              + deb.getFileName()
              + ")");
    }
    List<String> command = new ArrayList<>(List.of(dpkgDeb.toString()));
    command.addAll(args);
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    boolean finished = process.waitFor(120, TimeUnit.SECONDS);
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (!finished) {
      process.destroyForcibly();
      throw new IOException("dpkg-deb " + purpose + " timed out for " + deb.getFileName());
    }
    if (process.exitValue() != 0) {
      throw new IOException(
          "dpkg-deb "
              + purpose
              + " failed for "
              + deb.getFileName()
              + " (exit "
              + process.exitValue()
              + "): "
              + output.trim());
    }
  }

  private static void verifyDebContent(Path dir, Path deb)
      throws IOException, InterruptedException {
    Path controlDir = Files.createTempDirectory("pg-dump-18-md5sums-");
    Throwable primary = null;
    try {
      runDpkgDeb(List.of("-e", deb.toString(), controlDir.toString()), deb, "control extract");
      Path md5sums = controlDir.resolve(MD5SUMS_CONTROL_FILE);
      if (!Files.isRegularFile(md5sums)) {
        throw new IOException(
            "deb "
                + deb.getFileName()
                + " has no DEBIAN/"
                + MD5SUMS_CONTROL_FILE
                + " control file — unexpected package layout, refusing the unpacked tree; inspect "
                + deb);
      }
      try {
        verifyAgainstMd5sums(dir, Files.readAllLines(md5sums, StandardCharsets.UTF_8));
      } catch (IOException e) {

        throw new IOException(
            "integrity check failed for " + deb.getFileName() + ": " + e.getMessage(), e);
      }
    } catch (IOException | InterruptedException | RuntimeException e) {
      primary = e;
      throw e;
    } finally {
      try {
        deleteRecursively(controlDir);
      } catch (IOException | RuntimeException cleanupFailure) {
        if (primary != null) {
          primary.addSuppressed(cleanupFailure);
        } else {
          throw cleanupFailure;
        }
      }
    }
  }

  static void verifyAgainstMd5sums(Path dir, List<String> lines) throws IOException {
    for (String line : lines) {
      if (line.isBlank()) {
        continue;
      }
      Matcher matcher = MD5SUMS_LINE.matcher(line);
      if (!matcher.matches()) {
        throw new IOException(
            "malformed md5sums line (expected '<32-hex md5>  <relative path>'): " + line);
      }
      String expected = matcher.group(1);
      String relative = matcher.group(2);
      if (escapesDir(relative)) {
        throw new IOException("md5sums line escapes unpack dir (rejected): " + line);
      }
      Path file = dir.resolve(relative);
      if (!Files.isRegularFile(file)) {
        throw new IOException(
            "md5sums lists "
                + relative
                + " but it is missing under "
                + dir
                + " (incomplete unpack?)");
      }
      String actual = md5Hex(file);
      if (!actual.equalsIgnoreCase(expected)) {
        throw new IOException(
            "md5 mismatch for "
                + relative
                + " under "
                + dir
                + ": expected "
                + expected
                + ", got "
                + actual
                + " (corrupted download or unpack?)");
      }
    }
  }

  private static boolean escapesDir(String relative) {
    if (relative.startsWith("/")) {
      return true;
    }
    for (String segment : relative.split("/")) {
      if ("..".equals(segment)) {
        return true;
      }
    }
    return false;
  }

  private static String md5Hex(Path file) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("MD5");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("JVM lacks the mandatory MD5 algorithm", e);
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

  private static void deleteRecursively(Path root) throws IOException {
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }

  private static void writeWrapper(Path wrapper, Path dir) throws IOException {
    String libDir = dir.resolve(UNPACKED_LIB_DIR).toAbsolutePath().toString();
    String binary = dir.resolve(UNPACKED_BINARY).toAbsolutePath().toString();
    String script =
        "#!/bin/sh\n"
            + "# kailash IT/UT fixture wrapper (generated by PgDump18BinaryFixture - do not edit):\n"
            + "# pg_dump 18 unpacked from PGDG bookworm deb, libpq from the same tree.\n"
            + "export LD_LIBRARY_PATH=\""
            + libDir
            + "${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}\"\n"
            + "exec \""
            + binary
            + "\" \"$@\"\n";
    Files.writeString(wrapper, script, StandardCharsets.UTF_8);
    Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwxr-xr-x"));
  }
}
