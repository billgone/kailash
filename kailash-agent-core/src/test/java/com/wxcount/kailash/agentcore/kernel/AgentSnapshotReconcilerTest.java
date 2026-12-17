/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSnapshotReconcilerTest {

  @TempDir Path dir;

  private AgentSnapshotReconciler reconciler;

  @BeforeEach
  void setUp() {

    reconciler = new AgentSnapshotReconciler(dir);
  }

  @Test
  void liveRefFileKept_orphanAndTmpDeleted() throws IOException {
    Files.writeString(dir.resolve("live-ref.snap"), "live");
    Files.writeString(dir.resolve("orphan-ref.snap"), "orphan");
    Files.writeString(dir.resolve("writing.snap.tmp-uuid-1"), "tmp");
    Files.writeString(dir.resolve("unrelated.txt"), "keep");

    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    List<String> deleted = reconciler.reconcile(Set.of("live-ref"), fetchedAt);

    assertThat(deleted)
        .as("删除清单按文件名回报（回执 deleted 键的内容）")
        .containsExactlyInAnyOrder("orphan-ref.snap", "writing.snap.tmp-uuid-1");
    assertThat(Files.exists(dir.resolve("live-ref.snap"))).isTrue();
    assertThat(Files.exists(dir.resolve("orphan-ref.snap"))).isFalse();
    assertThat(Files.exists(dir.resolve("writing.snap.tmp-uuid-1"))).isFalse();
    assertThat(Files.exists(dir.resolve("unrelated.txt"))).isTrue();
  }

  @Test
  void missingDirIsNoOp() {
    AgentSnapshotReconciler missing = new AgentSnapshotReconciler(dir.resolve("no-such-dir"));

    assertThat(missing.reconcile(Set.of(), Instant.now())).isEmpty();
  }

  @Test
  void recentlyModifiedOrphanSkipped_inFlightProtection() throws IOException {
    Path orphan = dir.resolve("in-flight-ref.snap");
    Files.writeString(orphan, "payload");

    Instant fetchedAt = Instant.now();

    List<String> deleted = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(deleted).isEmpty();
    assertThat(Files.exists(orphan)).isTrue();
  }

  @Test
  void oldOrphanDeleted_outsideRecentWindow() throws IOException {
    Path orphan = dir.resolve("stale-orphan.snap");
    Files.writeString(orphan, "payload");

    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    List<String> deleted = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(deleted).containsExactly("stale-orphan.snap");
    assertThat(Files.exists(orphan)).isFalse();
  }

  @Test
  void brokenSymlinkOrphanTreatedAsOldAndDeleted() throws IOException {
    Path link = dir.resolve("broken-link.snap");
    try {
      Files.createSymbolicLink(link, dir.resolve("no-such-target"));
    } catch (UnsupportedOperationException | IOException e) {
      Assumptions.assumeTrue(false, "文件系统不支持符号链接: " + e);
    }
    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    List<String> deleted = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(deleted).containsExactly("broken-link.snap");
    assertThat(Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS)).isFalse();
  }

  @Test
  void unreadableDirScanReturnsPartialWithoutThrowing() throws IOException {
    Assumptions.assumeTrue(
        FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
        "非 POSIX 文件系统跳过（权限模拟不可用）");
    Path locked = dir.resolve("locked");
    Set<PosixFilePermission> noRead = PosixFilePermissions.fromString("-wx------");
    Files.createDirectory(locked, PosixFilePermissions.asFileAttribute(noRead));
    try {
      AgentSnapshotReconciler lockedReconciler = new AgentSnapshotReconciler(locked);

      assertThat(lockedReconciler.reconcile(Set.of(), Instant.now())).isEmpty();
    } finally {

      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void deleteFailureSkipsFileAndContinues() throws IOException {
    Path stuck = dir.resolve("stuck-orphan.snap");
    Files.createDirectory(stuck);
    Files.writeString(stuck.resolve("child"), "x");
    Files.writeString(dir.resolve("deletable-orphan.snap"), "orphan");
    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    List<String> deleted = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(deleted).containsExactly("deletable-orphan.snap");
    assertThat(Files.exists(stuck)).isTrue();
    assertThat(Files.exists(dir.resolve("deletable-orphan.snap"))).isFalse();
  }

  @Test
  void pushHandlerReconcilesAgainstPushedRefs() throws IOException {
    JsonRpcDispatcher dispatcher = registerWith(() -> false);
    Files.writeString(dir.resolve("orphan-ref.snap"), "orphan");
    Files.writeString(dir.resolve("live-ref.snap"), "live");

    Files.setLastModifiedTime(
        dir.resolve("orphan-ref.snap"),
        java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(120)));

    JsonRpcResponse response =
        dispatcher.dispatch(
            JsonRpcRequest.call("agent.reconcileSnapshots", List.of("live-ref"), 7L));

    assertThat(response.error()).isNull();
    assertThat(response.result())
        .as("回执形态 {deleted, skipped}（引擎消费方只读 skipped，deleted 是本轮删除文件名清单）")
        .isEqualTo(new AgentSnapshotReconciler.ReconcileResult(List.of("orphan-ref.snap"), false));
    assertThat(Files.exists(dir.resolve("orphan-ref.snap"))).isFalse();
    assertThat(Files.exists(dir.resolve("live-ref.snap"))).isTrue();
  }

  @Test
  void pushHandlerSkipsWhenBusyGateHit() throws IOException {
    JsonRpcDispatcher dispatcher = registerWith(() -> true);
    Files.writeString(dir.resolve("busy-orphan.snap"), "orphan");
    Files.setLastModifiedTime(
        dir.resolve("busy-orphan.snap"),
        java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(120)));

    JsonRpcResponse response =
        dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileSnapshots", List.of(), 8L));

    assertThat(response.result())
        .isEqualTo(new AgentSnapshotReconciler.ReconcileResult(List.of(), true));
    assertThat(Files.exists(dir.resolve("busy-orphan.snap")))
        .as("忙门命中时整轮跳过（在飞保护），孤儿留待重跑/重推")
        .isTrue();
  }

  @Test
  void pushHandlerRejectsNonArrayParams() {
    JsonRpcDispatcher dispatcher = registerWith(() -> false);

    JsonRpcResponse response =
        dispatcher.dispatch(
            JsonRpcRequest.call("agent.reconcileSnapshots", java.util.Map.of("refs", "x"), 9L));

    assertThat(response.error()).as("params 形态错按 JSON-RPC error 响应回执（引擎可感知）").isNotNull();
  }

  @Test
  void skippedPushReconciledOnInflightDrain() throws IOException {
    JsonRpcDispatcher dispatcher = registerWith(() -> true);
    Files.writeString(dir.resolve("drain-orphan.snap"), "orphan");
    Files.setLastModifiedTime(
        dir.resolve("drain-orphan.snap"),
        java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(120)));

    JsonRpcResponse skipped =
        dispatcher.dispatch(
            JsonRpcRequest.call("agent.reconcileSnapshots", List.of("live-x"), 10L));
    assertThat(skipped.result())
        .isEqualTo(new AgentSnapshotReconciler.ReconcileResult(List.of(), true));

    reconciler.reconcilePendingIfIdle(() -> false);

    assertThat(Files.exists(dir.resolve("drain-orphan.snap"))).as("忙门期间被跳过的清单在归零后本地重跑清理").isFalse();

    reconciler.reconcilePendingIfIdle(() -> false);
  }

  @Test
  void pendingKeptWhenBusyAgainAtDrainCallback() throws IOException {
    JsonRpcDispatcher dispatcher = registerWith(() -> true);
    Files.writeString(dir.resolve("race-orphan.snap"), "orphan");
    Files.setLastModifiedTime(
        dir.resolve("race-orphan.snap"),
        java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(120)));
    dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileSnapshots", List.of(), 11L));

    reconciler.reconcilePendingIfIdle(() -> true);
    assertThat(Files.exists(dir.resolve("race-orphan.snap"))).as("竞态窗口忙门命中：暂存保留不跑").isTrue();

    reconciler.reconcilePendingIfIdle(() -> false);
    assertThat(Files.exists(dir.resolve("race-orphan.snap"))).isFalse();
  }

  @Test
  void drainCallbackWithoutPendingIsNoOp() {
    reconciler.reconcilePendingIfIdle(() -> false);
  }

  private JsonRpcDispatcher registerWith(java.util.function.BooleanSupplier busyGate) {
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    reconciler.registerHandler(dispatcher, busyGate);
    return dispatcher;
  }
}
