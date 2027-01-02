/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class PgDumpClient {

  static final long DEFAULT_TIMEOUT_SECONDS = 300;

  private static final long DRAIN_JOIN_CAP_MILLIS = 10_000L;

  private static final long KILL_GRACE_SECONDS = 10L;

  private static final int STDERR_EXCERPT_LIMIT = 2000;

  private static final String JDBC_PREFIX = "jdbc:postgresql://";

  private static final Pattern MAJOR_PATTERN = Pattern.compile("(\\d+)\\.\\d+");

  @FunctionalInterface
  public interface ProcessFactory {
    Process start(List<String> command, Map<String, String> environment) throws IOException;
  }

  public record JdbcEndpoint(String host, int port, String database) {}

  private final String dumpBinary;
  private final ProcessFactory processFactory;

  private final Duration timeout;

  private final long drainJoinLimitMillis;

  public PgDumpClient(String dumpBinary) {
    this(dumpBinary, PgDumpClient::systemProcess);
  }

  public PgDumpClient(String dumpBinary, ProcessFactory processFactory) {
    this(dumpBinary, processFactory, Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS));
  }

  public PgDumpClient(String dumpBinary, ProcessFactory processFactory, Duration timeout) {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "timeout must be positive, got: " + timeout);
    }
    this.dumpBinary = dumpBinary;
    this.processFactory = processFactory;
    this.timeout = timeout;
    this.drainJoinLimitMillis = Math.min(timeout.toMillis(), DRAIN_JOIN_CAP_MILLIS);
  }

  public String dumpSchema(InstanceHandle instance, String schema, int serverMajor) {
    return dumpSchema(instance, schema, serverMajor, null);
  }

  public String dumpSchema(
      InstanceHandle instance, String schema, int serverMajor, String slotRole) {
    int clientMajor = clientMajor();
    requireClientSupportsServer(clientMajor, serverMajor);
    JdbcEndpoint endpoint = parseJdbcUrl(instance.endpoint());
    List<String> command =
        dumpCommand(schema, endpoint, instance.adminCredentials().username(), slotRole);
    Map<String, String> environment = Map.of("PGPASSWORD", instance.adminCredentials().password());
    long start = System.nanoTime();
    byte[] output = runProcess(command, environment, "pg_dump");
    long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

    log.info(
        "[pg-driver] pg_dump ok: schema={}, db={}, elapsedMs={}, bytes={}",
        schema,
        endpoint.database(),
        elapsedMs,
        output.length);
    return new String(output, StandardCharsets.UTF_8);
  }

  public int clientMajor() {
    String versionOutput =
        new String(
            runProcess(List.of(dumpBinary, "--version"), Map.of(), "pg_dump --version"),
            StandardCharsets.UTF_8);
    return parseMajor(versionOutput);
  }

  public static void requireClientSupportsServer(int clientMajor, int serverMajor) {
    if (clientMajor < serverMajor) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "pg_dump client major "
              + clientMajor
              + " is older than server major "
              + serverMajor
              + " (pg_dump refuses to dump newer servers) — upgrade the postgresql-client package"
              + " in the kailash image (Debian: apt install postgresql-client)");
    }
  }

  List<String> dumpCommand(String schema, JdbcEndpoint endpoint, String adminUser) {
    return dumpCommand(schema, endpoint, adminUser, null);
  }

  List<String> dumpCommand(
      String schema, JdbcEndpoint endpoint, String adminUser, String slotRole) {
    List<String> command =
        new ArrayList<>(
            List.of(
                dumpBinary,
                "--schema=" + schema,
                "--schema-only",
                "--no-owner",
                "--no-privileges",
                "--format=plain",
                "-h",
                endpoint.host(),
                "-p",
                String.valueOf(endpoint.port()),
                "-U",
                adminUser,
                "-d",
                endpoint.database()));
    if (slotRole != null && !slotRole.isBlank()) {
      command.add("--role=" + slotRole);
    }
    return List.copyOf(command);
  }

  public static JdbcEndpoint parseJdbcUrl(String endpoint) {
    if (endpoint == null || !endpoint.startsWith(JDBC_PREFIX)) {
      throw snapshotFailedEndpoint(endpoint);
    }
    String rest = endpoint.substring(JDBC_PREFIX.length());
    int slash = rest.indexOf('/');
    if (slash <= 0) {
      throw snapshotFailedEndpoint(endpoint);
    }
    String dbAndParams = rest.substring(slash + 1);
    int question = dbAndParams.indexOf('?');
    String database = question >= 0 ? dbAndParams.substring(0, question) : dbAndParams;
    if (database.isBlank()) {
      throw snapshotFailedEndpoint(endpoint);
    }
    String authority = rest.substring(0, slash);
    String host;
    int port = 5432;
    if (authority.startsWith("[")) {
      int close = authority.indexOf(']');
      if (close < 0) {
        throw snapshotFailedEndpoint(endpoint);
      }
      host = authority.substring(1, close);
      if (close + 2 < authority.length() && authority.charAt(close + 1) == ':') {
        port = parsePort(authority.substring(close + 2), endpoint);
      }
    } else {
      int colon = authority.indexOf(':');
      if (colon >= 0) {
        host = authority.substring(0, colon);
        port = parsePort(authority.substring(colon + 1), endpoint);
      } else {
        host = authority;
      }
    }
    return new JdbcEndpoint(host, port, database);
  }

  public static int parseMajor(String versionOutput) {
    Matcher matcher = MAJOR_PATTERN.matcher(versionOutput);
    if (!matcher.find()) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "cannot parse major version from pg_dump output: " + versionOutput);
    }
    return Integer.parseInt(matcher.group(1));
  }

  private static Process systemProcess(List<String> command, Map<String, String> environment)
      throws IOException {
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().putAll(environment);
    return builder.start();
  }

  private byte[] runProcess(List<String> command, Map<String, String> environment, String label) {
    Process process;
    try {
      process = processFactory.start(command, environment);
    } catch (IOException e) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          label + " failed to start (" + dumpBinary + "): " + e.getMessage(),
          e);
    }
    ByteArrayOutputStream stdoutBuffer = new ByteArrayOutputStream();
    ByteArrayOutputStream stderrBuffer = new ByteArrayOutputStream();

    AtomicReference<IOException> stdoutDrainFailure = new AtomicReference<>();
    Thread stdoutDrain =
        drainThread(
            "pg-dump-stdout-drain", process.getInputStream(), stdoutBuffer, stdoutDrainFailure);
    Thread stderrDrain =
        drainThread("pg-dump-stderr-drain", process.getErrorStream(), stderrBuffer, null);
    stdoutDrain.start();
    stderrDrain.start();
    try {
      boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (!finished) {
        process.destroyForcibly();
        process.waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS);

        boolean drained = joinDrain(stdoutDrain) & joinDrain(stderrDrain);
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED,
            label
                + " timed out after "
                + describe(timeout)
                + " and was killed"
                + (drained ? "" : " (output drain incomplete; captured bytes discarded)"));
      }
      joinDrain(stdoutDrain);
      joinDrain(stderrDrain);
      int exitCode = process.exitValue();
      if (exitCode != 0) {
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED,
            label + " exited with code " + exitCode + ": " + excerpt(stderrBuffer));
      }

      if (stdoutDrain.isAlive() || stderrDrain.isAlive()) {
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED,
            label
                + " exited but output drain did not finish within "
                + drainJoinLimitMillis
                + "ms — failing instead of returning a truncated dump");
      }
      IOException drainFailure = stdoutDrainFailure.get();
      if (drainFailure != null) {
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED,
            label + " stdout read failed: " + drainFailure.getMessage(),
            drainFailure);
      }
      return stdoutBuffer.toByteArray();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      process.destroyForcibly();
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, label + " interrupted", e);
    }
  }

  private static Thread drainThread(
      String name,
      InputStream stream,
      ByteArrayOutputStream sink,
      AtomicReference<IOException> failure) {
    Thread thread = new Thread(() -> drain(stream, sink, failure));
    thread.setName(name);
    thread.setDaemon(true);
    return thread;
  }

  private boolean joinDrain(Thread drainThread) throws InterruptedException {
    drainThread.join(drainJoinLimitMillis);
    return !drainThread.isAlive();
  }

  private static String describe(Duration timeout) {
    return timeout.toSeconds() > 0 ? timeout.toSeconds() + "s" : timeout.toMillis() + "ms";
  }

  private static void drain(
      InputStream stream, ByteArrayOutputStream sink, AtomicReference<IOException> failure) {
    try (stream) {
      stream.transferTo(sink);
    } catch (IOException e) {
      if (failure != null) {
        failure.set(e);
      }
    }
  }

  private static String excerpt(ByteArrayOutputStream stderr) {
    String trimmed = stderr.toString(StandardCharsets.UTF_8).trim();
    return trimmed.length() <= STDERR_EXCERPT_LIMIT
        ? trimmed
        : trimmed.substring(0, STDERR_EXCERPT_LIMIT) + "...(truncated)";
  }

  private static InternalErrorException snapshotFailedEndpoint(String endpoint) {
    return new InternalErrorException(
        SlotErrorCode.SNAPSHOT_FAILED,
        "unsupported pg endpoint for pg_dump (expecting jdbc:postgresql://host:port/db): "
            + endpoint);
  }

  private static int parsePort(String portSegment, String endpoint) {
    try {
      return Integer.parseInt(portSegment);
    } catch (NumberFormatException e) {
      throw snapshotFailedEndpoint(endpoint);
    }
  }
}
