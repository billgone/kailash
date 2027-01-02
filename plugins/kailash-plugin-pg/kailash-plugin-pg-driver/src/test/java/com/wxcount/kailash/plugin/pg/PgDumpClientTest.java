/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.pg.driver.PgDumpClient;
import com.wxcount.kailash.plugin.pg.driver.PgDumpClient.JdbcEndpoint;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PgDumpClientTest {

  private static final String PASSWORD = "s3cret-pw";

  private static final String DUMP_BINARY = "/opt/pg_dump";

  private static InstanceHandle handle(String endpoint) {
    return new InstanceHandle(
        "pg-1",
        "postgresql",
        "18",
        endpoint,
        null,
        new SlotCredentials("admin-user", PASSWORD, null),
        Map.of());
  }

  private static final class CapturingFactory implements PgDumpClient.ProcessFactory {
    final List<List<String>> commands = new ArrayList<>();
    final List<Map<String, String>> environments = new ArrayList<>();
    final java.util.ArrayDeque<Process> processes = new java.util.ArrayDeque<>();

    void enqueue(Process process) {
      processes.add(process);
    }

    @Override
    public Process start(List<String> command, Map<String, String> environment) throws IOException {
      commands.add(command);
      environments.add(environment);
      Process next = processes.poll();
      if (next == null) {
        throw new IOException("no stub process configured");
      }
      return next;
    }
  }

  private static Process processOf(String stdout, String stderr, int exitCode, boolean finishes)
      throws InterruptedException {
    Process process = mock(Process.class);
    when(process.getInputStream())
        .thenReturn(new ByteArrayInputStream(stdout.getBytes(StandardCharsets.UTF_8)));
    when(process.getErrorStream())
        .thenReturn(new ByteArrayInputStream(stderr.getBytes(StandardCharsets.UTF_8)));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(finishes);
    when(process.exitValue()).thenReturn(exitCode);
    return process;
  }

  private static Process hungProcess(AtomicBoolean destroyed) throws InterruptedException {
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(neverEofStream());
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false);
    doAnswer(
            invocation -> {
              destroyed.set(true);
              return null;
            })
        .when(process)
        .destroyForcibly();
    return process;
  }

  private static InputStream neverEofStream() {
    CountDownLatch never = new CountDownLatch(1);
    return new InputStream() {
      @Override
      public int read() throws IOException {
        try {
          never.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("interrupted while blocked", e);
        }
        throw new AssertionError("unreachable: latch never counted down");
      }
    };
  }

  private static InputStream delayedEofStream(String content) {
    byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
    return new InputStream() {
      private int pos = 0;
      private boolean delayed = false;

      @Override
      public int read() throws IOException {
        if (pos >= bytes.length && !delayed) {
          delayed = true;
          try {
            Thread.sleep(100);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
          }
        }
        return pos < bytes.length ? bytes[pos++] & 0xFF : -1;
      }
    };
  }

  private static InputStream failingStream(String partial) {
    byte[] bytes = partial.getBytes(StandardCharsets.UTF_8);
    return new InputStream() {
      private int pos = 0;

      @Override
      public int read() throws IOException {
        if (pos < bytes.length) {
          return bytes[pos++] & 0xFF;
        }
        throw new IOException("pipe broken");
      }
    };
  }

  @Test
  void threeArgumentDumpCommandDefaultsSlotRoleToNull() {
    PgDumpClient client = new PgDumpClient(DUMP_BINARY, new CapturingFactory());
    List<String> command =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            client, "dumpCommand", "app", new JdbcEndpoint("pg-host", 5432, "db"), "admin-user");
    assertThat(command).contains("--schema=app", "-h", "pg-host", "-p", "5432", "-U", "admin-user");
  }

  private static PgDumpClient client(CapturingFactory factory) {
    return new PgDumpClient(DUMP_BINARY, factory);
  }

  @Test
  void dumpSchema_assemblesExpectedArgv_andPasswordOnlyInEnvironment() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processOf("-- dump body", "", 0, true));
    PgDumpClient client = client(factory);

    client.dumpSchema(handle("jdbc:postgresql://10.0.0.8:5433/kailash"), "kg_ab12cd34", 18);

    assertThat(factory.commands.get(1))
        .containsExactly(
            DUMP_BINARY,
            "--schema=kg_ab12cd34",
            "--schema-only",
            "--no-owner",
            "--no-privileges",
            "--format=plain",
            "-h",
            "10.0.0.8",
            "-p",
            "5433",
            "-U",
            "admin-user",
            "-d",
            "kailash");

    assertThat(String.join(" ", factory.commands.get(1))).doesNotContain(PASSWORD);
    assertThat(factory.environments.get(1)).containsEntry("PGPASSWORD", PASSWORD);

    assertThat(factory.commands.get(0)).containsExactly(DUMP_BINARY, "--version");
  }

  @Test
  void dumpSchema_returnsStdoutText() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    String dump = "-- PostgreSQL database dump\n\\restrict tok\nCREATE TABLE t (id int);\n";
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processOf(dump, "", 0, true));

    String out = client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18);

    assertThat(out).isEqualTo(dump);
  }

  @Test
  void dumpSchema_nonZeroExit_wrapsStderrWithoutPassword() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processOf("", "pg_dump: error: connection refused", 1, true));

    assertThatThrownBy(
            () -> client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("exited with code 1")
        .hasMessageContaining("connection refused")
        .hasMessageNotContaining(PASSWORD)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void dumpSchema_hungStdout_timesOut_destroysForciblyAndThrows() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    AtomicBoolean destroyed = new AtomicBoolean(false);
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(hungProcess(destroyed));

    PgDumpClient client = new PgDumpClient(DUMP_BINARY, factory, Duration.ofMillis(200));

    assertThatThrownBy(() -> client.dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("timed out after 200ms")
        .hasMessageContaining("output drain incomplete")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    assertThat(destroyed.get()).isTrue();
  }

  @Test
  void dumpSchema_normalCompletion_returnsFullStdoutViaDrainThread() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    String dump = "-- PostgreSQL database dump\nCREATE TABLE kg_x.t (id int);\n";
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    Process dumpProcess = mock(Process.class);
    when(dumpProcess.getInputStream()).thenReturn(delayedEofStream(dump));
    when(dumpProcess.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(dumpProcess.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(dumpProcess.exitValue()).thenReturn(0);
    factory.enqueue(dumpProcess);

    String out = client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18);

    assertThat(out).isEqualTo(dump);
  }

  @Test
  void dumpSchema_stdoutDrainFails_throwsInsteadOfTruncatedOutput() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    Process brokenStdout = mock(Process.class);
    when(brokenStdout.getInputStream()).thenReturn(failingStream("-- partial"));
    when(brokenStdout.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(brokenStdout.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(brokenStdout.exitValue()).thenReturn(0);
    factory.enqueue(brokenStdout);

    assertThatThrownBy(
            () -> client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("stdout read failed")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void dumpSchema_startFails_throwsSnapshotFailed() {
    CapturingFactory factory = new CapturingFactory();

    assertThatThrownBy(
            () -> client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("failed to start")
        .hasMessageContaining(DUMP_BINARY)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void dumpSchema_clientOlderThanServer_failsFastBeforeDump() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 15.16 (Debian 15.16-0+deb12u1)", "", 0, true));

    assertThatThrownBy(
            () -> client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("client major 15")
        .hasMessageContaining("server major 18")
        .hasMessageContaining("postgresql-client")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    assertThat(factory.commands).hasSize(1);
    assertThat(factory.commands.get(0)).containsExactly(DUMP_BINARY, "--version");
  }

  @Test
  void dumpSchema_clientSameMajorAsServer_proceedsToDump() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6 (...)", "", 0, true));
    factory.enqueue(processOf("-- dump", "", 0, true));

    String dump = client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18);

    assertThat(dump).isEqualTo("-- dump");
  }

  @Test
  void clientMajor_parsesVersionOutput() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6 (Debian 18.6-3.pgdg12+1)\n", "", 0, true));

    assertThat(client(factory).clientMajor()).isEqualTo(18);
  }

  @Test
  void clientMajor_unparsableOutput_throwsSnapshotFailed() throws InterruptedException {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("garbage output", "", 0, true));

    assertThatThrownBy(() -> client(factory).clientMajor())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("cannot parse major version");
  }

  @Test
  void parseJdbcUrl_forms() {
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://h:5432/db"))
        .isEqualTo(new JdbcEndpoint("h", 5432, "db"));
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://h/db"))
        .isEqualTo(new JdbcEndpoint("h", 5432, "db"));
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://h:5433/db?sslmode=disable"))
        .isEqualTo(new JdbcEndpoint("h", 5433, "db"));
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://[::1]:5434/db"))
        .isEqualTo(new JdbcEndpoint("::1", 5434, "db"));
  }

  @Test
  void parseJdbcUrl_malformed_throwsSnapshotFailed() {
    for (String bad :
        new String[] {
          null,
          "http://h:5432/db",
          "jdbc:postgresql://h",
          "jdbc:postgresql://h:5432/",
          "jdbc:postgresql://[::1:5432/db"
        }) {
      assertThatThrownBy(() -> PgDumpClient.parseJdbcUrl(bad))
          .as("endpoint=%s", bad)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("unsupported pg endpoint");
    }
  }

  @Test
  void requireClientSupportsServer_equalOrNewerClient_passes() {

    assertDoesNotThrow(
        () -> {
          PgDumpClient.requireClientSupportsServer(18, 18);
          PgDumpClient.requireClientSupportsServer(19, 18);
        });
  }

  @Test
  void requireClientSupportsServer_olderClient_throwsSnapshotFailed() {
    assertThatThrownBy(() -> PgDumpClient.requireClientSupportsServer(15, 18))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void constructor_invalidTimeoutVariants_failFast() {
    assertThatThrownBy(() -> new PgDumpClient(DUMP_BINARY, new CapturingFactory(), null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeout must be positive");
    assertThatThrownBy(() -> new PgDumpClient(DUMP_BINARY, new CapturingFactory(), Duration.ZERO))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeout must be positive");
    assertThatThrownBy(
            () -> new PgDumpClient(DUMP_BINARY, new CapturingFactory(), Duration.ofMillis(-1L)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeout must be positive");
  }

  @Test
  void dumpSchema_timeoutWithDrainComplete_messageWithoutIncompleteSuffix() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));

    factory.enqueue(processOf("", "", 0, false));
    PgDumpClient client = new PgDumpClient(DUMP_BINARY, factory, Duration.ofSeconds(2));

    assertThatThrownBy(() -> client.dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("timed out after 2s")
        .hasMessageNotContaining("output drain incomplete")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void dumpSchema_exitedButDrainIncomplete_throwsSnapshotFailed() throws Exception {
    CapturingFactory factory = new CapturingFactory();

    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processWithStreams(neverEofStream(), emptyStream(), 0, true));

    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processWithStreams(emptyStream(), neverEofStream(), 0, true));
    PgDumpClient client = new PgDumpClient(DUMP_BINARY, factory, Duration.ofMillis(200));

    for (int call = 0; call < 2; call++) {
      assertThatThrownBy(() -> client.dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
          .as("call=%d", call)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("output drain did not finish")
          .extracting(e -> ((InternalErrorException) e).getErrorCode())
          .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    }
  }

  @Test
  void dumpSchema_waitForInterrupted_restoresInterruptFlagAndThrows() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    Process interrupting = mock(Process.class);
    when(interrupting.getInputStream()).thenReturn(emptyStream());
    when(interrupting.getErrorStream()).thenReturn(emptyStream());
    when(interrupting.waitFor(anyLong(), any(TimeUnit.class)))
        .thenThrow(new InterruptedException("test interrupt"));
    factory.enqueue(interrupting);
    PgDumpClient client = new PgDumpClient(DUMP_BINARY, factory, Duration.ofMillis(200));

    assertThatThrownBy(() -> client.dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("interrupted")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    verify(interrupting).destroyForcibly();

    assertThat(Thread.interrupted()).isTrue();
  }

  @Test
  void dumpSchema_stderrDrainFails_silentlyIgnored_dumpStillSucceeds() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    Process brokenStderr = mock(Process.class);
    when(brokenStderr.getInputStream())
        .thenReturn(new ByteArrayInputStream("-- dump".getBytes(StandardCharsets.UTF_8)));
    when(brokenStderr.getErrorStream()).thenReturn(failingStream(""));
    when(brokenStderr.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(brokenStderr.exitValue()).thenReturn(0);
    factory.enqueue(brokenStderr);

    String out = client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18);

    assertThat(out).isEqualTo("-- dump");
  }

  @Test
  void dumpSchema_nonZeroExit_oversizedStderr_truncatedInMessage() throws Exception {
    CapturingFactory factory = new CapturingFactory();
    factory.enqueue(processOf("pg_dump (PostgreSQL) 18.6", "", 0, true));
    factory.enqueue(processOf("", "x".repeat(3000), 1, true));

    assertThatThrownBy(
            () -> client(factory).dumpSchema(handle("jdbc:postgresql://h:5432/db"), "kg_x", 18))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("exited with code 1")
        .hasMessageContaining("...(truncated)")
        .extracting(e -> ((InternalErrorException) e).getMessage().length())
        .satisfies(
            length ->
                org.assertj.core.api.Assertions.assertThat(length)
                    .isLessThan("pg_dump exited with code 1: ".length() + 2100));
  }

  @Test
  void parseJdbcUrl_ipv6WithoutPort_defaultsTo5432() {
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://[::1]/db"))
        .isEqualTo(new JdbcEndpoint("::1", 5432, "db"));
    assertThat(PgDumpClient.parseJdbcUrl("jdbc:postgresql://[::1]junk/db"))
        .isEqualTo(new JdbcEndpoint("::1", 5432, "db"));
  }

  @Test
  void parseJdbcUrl_malformedPort_throwsSnapshotFailed() {
    for (String bad :
        new String[] {"jdbc:postgresql://h:abc/db", "jdbc:postgresql://[::1]:abc/db"}) {
      assertThatThrownBy(() -> PgDumpClient.parseJdbcUrl(bad))
          .as("endpoint=%s", bad)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("unsupported pg endpoint")
          .extracting(e -> ((InternalErrorException) e).getErrorCode())
          .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    }
  }

  private static InputStream emptyStream() {
    return new ByteArrayInputStream(new byte[0]);
  }

  private static Process processWithStreams(
      InputStream stdout, InputStream stderr, int exitCode, boolean finishes)
      throws InterruptedException {
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(stdout);
    when(process.getErrorStream()).thenReturn(stderr);
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(finishes);
    when(process.exitValue()).thenReturn(exitCode);
    return process;
  }
}
