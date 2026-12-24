/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.jdbc.JdbcUrl;
import com.wxcount.common.jdbc.JdbcUrlParseException;
import com.wxcount.common.jdbc.JdbcUrlParser;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class MysqldumpRunner {

  public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);

  private static final String MYSQL_URL_PREFIX = "jdbc:mysql://";

  public interface ProcessStarter {
    Process start(ProcessBuilder processBuilder) throws IOException;
  }

  public static final ProcessStarter PROCESS_BUILDER_START = ProcessBuilder::start;

  private final String binary;

  private final Duration timeout;

  private final ProcessStarter starter;

  public MysqldumpRunner(String binary) {
    this(binary, DEFAULT_TIMEOUT);
  }

  public MysqldumpRunner(String binary, Duration timeout) {
    this(binary, timeout, PROCESS_BUILDER_START);
  }

  public MysqldumpRunner(String binary, Duration timeout, ProcessStarter starter) {
    this.binary = binary;
    this.timeout = timeout;
    this.starter = starter;
  }

  public byte[] dump(InstanceHandle instance, String database) {
    List<String> command =
        command(
            binary,
            hostOf(instance.endpoint()),
            portOf(instance.endpoint()),
            instance.adminCredentials().username(),
            database);
    ProcessBuilder processBuilder = new ProcessBuilder(command);

    processBuilder.environment().put("MYSQL_PWD", instance.adminCredentials().password());
    Process process;
    try {
      process = starter.start(processBuilder);
    } catch (IOException e) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump could not be started (binary=" + binary + "): " + e.getMessage(),
          e);
    }
    StringBuilder stderr = new StringBuilder();

    ByteArrayOutputStream stdoutBuffer = new ByteArrayOutputStream();
    AtomicReference<IOException> stdoutDrainFailure = new AtomicReference<>();
    Thread stdoutDrainer =
        drainThread(
            "mysqldump-stdout-drain",
            process.getInputStream(),
            text -> stdoutBuffer.writeBytes(text.getBytes(StandardCharsets.UTF_8)),
            stdoutDrainFailure);
    Thread stderrDrainer =
        drainThread("mysqldump-stderr-drain", process.getErrorStream(), stderr::append, null);
    stdoutDrainer.start();
    stderrDrainer.start();
    try {

      if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {

        process.destroyForcibly();
        process.waitFor(DRAIN_JOIN_LIMIT_SECONDS, TimeUnit.SECONDS);
        boolean drained = joinDrain(stdoutDrainer) & joinDrain(stderrDrainer);
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED,
            "mysqldump timed out after "
                + timeout.toMillis()
                + "ms (database="
                + database
                + ") and was killed"
                + (drained ? "" : " (output drain incomplete; captured bytes discarded)")
                + ", stderr: "
                + stderr);
      }
      joinDrain(stdoutDrainer);
      joinDrain(stderrDrainer);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      process.destroyForcibly();
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump wait interrupted (database=" + database + ")",
          e);
    }

    if (stdoutDrainer.isAlive() || stderrDrainer.isAlive()) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump exited but output drain did not finish (database="
              + database
              + ") — failing instead of returning a truncated dump");
    }
    IOException drainFailure = stdoutDrainFailure.get();
    if (drainFailure != null) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump stdout could not be read (database="
              + database
              + "): "
              + drainFailure.getMessage(),
          drainFailure);
    }
    int exitCode = process.exitValue();
    if (exitCode != 0) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump failed with exit code "
              + exitCode
              + " (database="
              + database
              + "), stderr: "
              + stderr);
    }
    if (!stderr.toString().isBlank()) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysqldump emitted warnings on stderr (database=" + database + "): " + stderr);
    }
    return stdoutBuffer.toByteArray();
  }

  public static List<String> command(
      String binary, String host, int port, String user, String database) {
    return List.of(
        binary,
        "--single-transaction",
        "--no-data",
        "--routines",
        "--triggers",
        "--events",
        "--set-gtid-purged=OFF",

        "--no-tablespaces",
        "--skip-masking-policies",
        "-h",
        host,
        "-P",
        String.valueOf(port),
        "-u",
        user,
        database);
  }

  @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
  public static String hostOf(String endpoint) {
    String host = parseEndpoint(endpoint).host();

    return "localhost".equals(host) ? "127.0.0.1" : host;
  }

  public static int portOf(String endpoint) {
    Integer port = parseEndpoint(endpoint).port();
    return port == null ? 3306 : port;
  }

  private static JdbcUrl parseEndpoint(String endpoint) {
    if (endpoint == null || !endpoint.startsWith(MYSQL_URL_PREFIX)) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "mysql instance endpoint is not a jdbc:mysql:// URL: " + endpoint);
    }
    try {
      return JdbcUrlParser.parse(endpoint);
    } catch (JdbcUrlParseException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "invalid mysql instance endpoint: " + e.getMessage(),
          e);
    }
  }

  private static Thread drainThread(
      String name,
      InputStream stream,
      Consumer<String> sink,
      AtomicReference<IOException> failure) {
    Thread thread =
        new Thread(
            () -> {
              try (InputStream input = stream) {
                sink.accept(new String(input.readAllBytes(), StandardCharsets.UTF_8));
              } catch (IOException e) {
                if (failure != null) {
                  failure.set(e);
                } else {
                  sink.accept("\n[stderr drain failed: " + e.getMessage() + "]");
                }
              }
            });
    thread.setName(name);
    thread.setDaemon(true);
    return thread;
  }

  private static boolean joinDrain(Thread drainThread) throws InterruptedException {
    drainThread.join(DRAIN_JOIN_LIMIT_SECONDS * 1000L);
    return !drainThread.isAlive();
  }

  private static final long DRAIN_JOIN_LIMIT_SECONDS = 10;
}
