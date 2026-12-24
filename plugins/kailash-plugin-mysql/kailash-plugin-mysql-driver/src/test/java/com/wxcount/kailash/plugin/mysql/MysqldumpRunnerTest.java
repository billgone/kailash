/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.driver.MysqldumpRunner;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MysqldumpRunnerTest {

  private static final InstanceHandle INSTANCE =
      new InstanceHandle(
          "ut-mysql",
          "mysql",
          "8.4",
          "jdbc:mysql://uthost:13307/",
          null,
          new SlotCredentials("root", "s3cret-pw", null),
          Map.of());

  private record Fixture(MysqldumpRunner runner, List<ProcessBuilder> capture, Process process) {}

  private static Fixture fixture(int exitCode, String stdout, String stderr, boolean finished)
      throws Exception {
    Process process = mock(Process.class);
    when(process.getInputStream())
        .thenReturn(new ByteArrayInputStream(stdout.getBytes(StandardCharsets.UTF_8)));
    when(process.getErrorStream())
        .thenReturn(new ByteArrayInputStream(stderr.getBytes(StandardCharsets.UTF_8)));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(finished);
    when(process.exitValue()).thenReturn(exitCode);
    when(process.destroyForcibly()).thenReturn(process);
    List<ProcessBuilder> capture = new java.util.ArrayList<>();
    MysqldumpRunner runner =
        new MysqldumpRunner(
            "mysqldump",
            Duration.ofSeconds(5),
            pb -> {
              capture.add(pb);
              return process;
            });
    return new Fixture(runner, capture, process);
  }

  @Test
  void dump_success_returnsStdout_andCommandCarriesNoPassword() throws Exception {
    Fixture fixture = fixture(0, "-- dump output --", "", true);

    byte[] out = fixture.runner().dump(INSTANCE, "kg-abcdef01");

    assertThat(new String(out, StandardCharsets.UTF_8)).isEqualTo("-- dump output --");
    assertThat(fixture.capture()).hasSize(1);
    ProcessBuilder pb = fixture.capture().get(0);

    assertThat(pb.command())
        .containsExactly(
            "mysqldump",
            "--single-transaction",
            "--no-data",
            "--routines",
            "--triggers",
            "--events",
            "--set-gtid-purged=OFF",
            "--no-tablespaces",
            "--skip-masking-policies",
            "-h",
            "uthost",
            "-P",
            "13307",
            "-u",
            "root",
            "kg-abcdef01");
    assertThat(String.join(" ", pb.command())).doesNotContain("s3cret-pw");

    assertThat(pb.environment()).containsEntry("MYSQL_PWD", "s3cret-pw");
  }

  @Test
  void dump_nonZeroExit_wrappedAsSnapshotFailedWithStderr() throws Exception {
    Fixture fixture = fixture(2, "", "mysqldump: Got error: 1049", true);
    assertThatThrownBy(() -> fixture.runner().dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("exit code 2")
        .hasMessageContaining("Got error: 1049");
  }

  @Test
  void dump_zeroExitWithStderr_failsFast() throws Exception {
    Fixture fixture = fixture(0, "partial", "Warning: something odd", true);
    assertThatThrownBy(() -> fixture.runner().dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("stderr")
        .hasMessageContaining("Warning: something odd");
  }

  @Test
  void dump_startFailure_wrappedAsSnapshotFailed() {
    MysqldumpRunner runner =
        new MysqldumpRunner(
            "mysqldump-not-installed",
            Duration.ofSeconds(5),
            pb -> {
              throw new IOException("Cannot run program \"mysqldump-not-installed\": error=2");
            });
    assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("mysqldump-not-installed")
        .hasMessageContaining("could not be started");
  }

  @Test
  void dump_hungStdout_timesOut_destroysForciblyAndThrows() throws Exception {
    HungStream hungStdout = new HungStream();
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(hungStdout);
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));

    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false, true);
    when(process.exitValue()).thenReturn(0);
    doAnswer(
            inv -> {
              hungStdout.release();
              return process;
            })
        .when(process)
        .destroyForcibly();
    List<ProcessBuilder> capture = new java.util.ArrayList<>();
    MysqldumpRunner runner =
        new MysqldumpRunner(
            "mysqldump",
            Duration.ofMillis(200),
            pb -> {
              capture.add(pb);
              return process;
            });

    assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("timed out after 200ms");
    InOrder order = Mockito.inOrder(process);
    order.verify(process).destroyForcibly();
  }

  @Test
  void dump_slowStdout_returnsFullOutputViaDrainThread() throws Exception {
    String payload = "-- slow dump output --";
    InputStream slowStdout =
        new InputStream() {
          private boolean read = false;

          @Override
          public int read() throws IOException {
            if (read) {
              return -1;
            }
            try {
              Thread.sleep(100);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new IOException("interrupted", e);
            }
            read = true;
            return payload.charAt(0);
          }

          @Override
          public int read(byte[] b, int off, int len) throws IOException {
            if (read) {
              return -1;
            }
            int first = read();
            if (first == -1) {
              return -1;
            }
            b[off] = (byte) first;
            int n = 1;
            for (int i = 1; i < len && i < payload.length(); i++) {
              b[off + i] = (byte) payload.charAt(i);
              n++;
            }
            read = true;
            return n;
          }
        };
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(slowStdout);
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    MysqldumpRunner runner = new MysqldumpRunner("mysqldump", Duration.ofSeconds(5), pb -> process);

    byte[] out = runner.dump(INSTANCE, "kg-abcdef01");

    assertThat(new String(out, StandardCharsets.UTF_8)).isEqualTo(payload);
  }

  @Test
  void dump_stdoutDrainFails_throwsInsteadOfTruncatedOutput() throws Exception {
    InputStream failingStdout =
        new InputStream() {
          @Override
          public int read() throws IOException {
            throw new IOException("pipe broken");
          }
        };
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(failingStdout);
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    MysqldumpRunner runner = new MysqldumpRunner("mysqldump", Duration.ofSeconds(5), pb -> process);

    assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("stdout could not be read")
        .hasMessageContaining("pipe broken");
  }

  @Test
  void dump_timeout_drainStillBlocked_notesIncompleteDrain() throws Exception {
    HungStream hungStdout = new HungStream();
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(hungStdout);
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));

    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false);
    when(process.exitValue()).thenReturn(0);
    MysqldumpRunner runner =
        new MysqldumpRunner("mysqldump", Duration.ofMillis(200), pb -> process);

    try {
      assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
          .isInstanceOfSatisfying(
              InternalErrorException.class,
              e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
          .hasMessageContaining("timed out after 200ms")
          .hasMessageContaining("output drain incomplete; captured bytes discarded");
    } finally {
      hungStdout.release();
    }
  }

  @Test
  void dump_waitInterrupted_destroysProcessAndRestoresInterruptFlag() throws Exception {
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class)))
        .thenThrow(new InterruptedException("ut shutdown"));
    when(process.destroyForcibly()).thenReturn(process);

    assertThatThrownBy(
            () ->
                new MysqldumpRunner("mysqldump", Duration.ofSeconds(5), pb -> process)
                    .dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("wait interrupted")
        .hasMessageContaining("kg-abcdef01");
    verify(process).destroyForcibly();

    assertThat(Thread.interrupted()).isTrue();
  }

  @Test
  void dump_exitsButDrainStillAlive_failsInsteadOfTruncatedDump() throws Exception {
    HungStream hungStdout = new HungStream();
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(hungStdout);
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    MysqldumpRunner runner =
        new MysqldumpRunner("mysqldump", Duration.ofMillis(200), pb -> process);

    try {
      assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
          .isInstanceOfSatisfying(
              InternalErrorException.class,
              e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
          .hasMessageContaining("exited but output drain did not finish")
          .hasMessageContaining("truncated dump");
    } finally {
      hungStdout.release();
    }
  }

  @Test
  void dump_stderrDrainFails_surfacesAsStderrGuardFailure() throws Exception {
    InputStream failingStderr =
        new InputStream() {
          @Override
          public int read() throws IOException {
            throw new IOException("stderr pipe broken");
          }
        };
    Process process = mock(Process.class);
    when(process.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.getErrorStream()).thenReturn(failingStderr);
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    MysqldumpRunner runner = new MysqldumpRunner("mysqldump", Duration.ofSeconds(5), pb -> process);

    assertThatThrownBy(() -> runner.dump(INSTANCE, "kg-abcdef01"))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED))
        .hasMessageContaining("stderr")
        .hasMessageContaining("[stderr drain failed: stderr pipe broken]");
  }

  private static final class HungStream extends InputStream {
    private final CountDownLatch released = new CountDownLatch(1);

    @Override
    public int read() throws IOException {
      try {
        released.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("interrupted while hung", e);
      }
      throw new IOException("stream closed by destroy");
    }

    void release() {
      released.countDown();
    }
  }

  @Test
  void endpointParsing_hostPort_andDefaults() {
    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://h:3307/")).isEqualTo("h");
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://h:3307/")).isEqualTo(3307);
    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://h/")).isEqualTo("h");
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://h/")).isEqualTo(3306);
    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://h:3307/db?useSSL=false")).isEqualTo("h");
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://h:3307/db?useSSL=false")).isEqualTo(3307);

    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://[::1]:3307/")).isEqualTo("::1");
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://[::1]:3307/")).isEqualTo(3307);

    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://localhost:33471/")).isEqualTo("127.0.0.1");
  }

  @Test
  void endpointParsing_nonMysqlUrl_failsFast() {

    assertThatThrownBy(() -> MysqldumpRunner.hostOf("jdbc:postgresql://h:5432/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("jdbc:postgresql://h:5432/");
    assertThatThrownBy(() -> MysqldumpRunner.portOf("jdbc:mysql://h:not-a-port/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not-a-port");
  }

  @Test
  void endpointParsing_queryWithoutPath_isStripped() {
    assertThat(MysqldumpRunner.hostOf("jdbc:mysql://h:3306?useSSL=false")).isEqualTo("h");
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://h:3306?useSSL=false")).isEqualTo(3306);
    assertThat(MysqldumpRunner.portOf("jdbc:mysql://h?useSSL=false")).isEqualTo(3306);
  }
}
