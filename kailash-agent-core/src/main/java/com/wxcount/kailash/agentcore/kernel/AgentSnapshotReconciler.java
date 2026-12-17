/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcMethodHandler;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AgentSnapshotReconciler {

  static final String METHOD_RECONCILE_SNAPSHOTS = "agent.reconcileSnapshots";

  static final Duration RECENT_WINDOW = Duration.ofSeconds(60);

  private final Path dir;

  private final AtomicReference<Set<String>> pendingRefs = new AtomicReference<>();

  public AgentSnapshotReconciler(Path dir) {
    this.dir = dir;
  }

  public void registerHandler(JsonRpcDispatcher dispatcher, BooleanSupplier busyGate) {
    dispatcher.register(METHOD_RECONCILE_SNAPSHOTS, reconcileHandler(busyGate));
  }

  private JsonRpcMethodHandler reconcileHandler(BooleanSupplier busyGate) {
    return request -> handlePush(request, busyGate);
  }

  private ReconcileResult handlePush(JsonRpcRequest request, BooleanSupplier busyGate) {
    return reconcilePushed(liveRefsOf(request), busyGate);
  }

  public ReconcileResult reconcilePushed(Set<String> liveRefs, BooleanSupplier busyGate) {
    if (busyGate.getAsBoolean()) {
      pendingRefs.set(liveRefs);
      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-snapshot-reconcile] push skipped, operation in flight (will re-push on next"
                + " trigger; local retry armed for inflight drain)");
      }
      return new ReconcileResult(List.of(), true);
    }
    return reconcileNow(liveRefs);
  }

  private ReconcileResult reconcileNow(Set<String> liveRefs) {
    Instant refsFetchedAt = Instant.now();
    List<String> deleted = reconcile(liveRefs, refsFetchedAt);
    if (log.isDebugEnabled()) {
      log.debug(
          "[agent-snapshot-reconcile] reconcile done, liveRefs={}, deleted={}",
          liveRefs.size(),
          deleted.size());
    }
    return new ReconcileResult(deleted, false);
  }

  public void reconcilePendingIfIdle(BooleanSupplier busyGate) {
    Set<String> refs = pendingRefs.getAndSet(null);
    if (refs == null) {
      return;
    }
    if (busyGate.getAsBoolean()) {

      pendingRefs.set(refs);
      return;
    }
    log.info(
        "[agent-snapshot-reconcile] re-running skipped push after inflight drain, refs={}",
        refs.size());
    reconcileNow(refs);
  }

  private static Set<String> liveRefsOf(JsonRpcRequest request) {
    if (!(request.params() instanceof List<?> refs)) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "agent.reconcileSnapshots params must be an array of refs, got: "
              + (request.params() == null ? "null" : request.params().getClass().getSimpleName()));
    }
    Set<String> liveRefs = new HashSet<>(refs.size());
    for (Object ref : refs) {
      if (ref instanceof String s && !s.isBlank()) {
        liveRefs.add(s);
      }
    }
    return liveRefs;
  }

  public record ReconcileResult(List<String> deleted, boolean skipped) {}

  public List<String> reconcile(Set<String> liveRefs, Instant refsFetchedAt) {
    if (!Files.isDirectory(dir)) {
      return List.of();
    }
    Instant recentCutoff = refsFetchedAt.minus(RECENT_WINDOW);
    List<String> deleted = new ArrayList<>();
    try (Stream<Path> files = Files.list(dir)) {
      for (Path file : (Iterable<Path>) files::iterator) {

        Path fileName = file.getFileName();
        if (fileName == null) {
          continue;
        }
        String name = fileName.toString();
        boolean orphanSnap =
            name.endsWith(FileSystemSnapshotStore.suffix())
                && !name.contains(FileSystemSnapshotStore.tmpInfix())
                && !liveRefs.contains(
                    name.substring(0, name.length() - FileSystemSnapshotStore.suffix().length()));
        boolean tmpResidual = name.contains(FileSystemSnapshotStore.tmpInfix());
        if (!orphanSnap && !tmpResidual) {
          continue;
        }
        if (isModifiedAfter(file, recentCutoff)) {

          if (log.isDebugEnabled()) {
            log.debug(
                "[agent-snapshot-reconcile] skip recently modified file (in-flight?): {}", name);
          }
          continue;
        }
        try {
          Files.deleteIfExists(file);
          deleted.add(name);
          log.info("[agent-snapshot-reconcile] removed orphan file: {}", name);
        } catch (IOException e) {
          log.error("[agent-snapshot-reconcile] delete failed, file={}", name, e);
        }
      }
    } catch (IOException | UncheckedIOException e) {
      log.error("[agent-snapshot-reconcile] scan failed, dir={}", dir, e);
      return deleted;
    }
    if (!deleted.isEmpty()) {
      log.info("[agent-snapshot-reconcile] done, dir={}, deleted={}", dir, deleted.size());
    }
    return deleted;
  }

  private static boolean isModifiedAfter(Path file, Instant cutoff) {
    try {
      return Files.getLastModifiedTime(file).toInstant().isAfter(cutoff);
    } catch (IOException e) {
      if (log.isDebugEnabled()) {
        log.debug("[agent-snapshot-reconcile] mtime read failed, treat as old: {}", file, e);
      }
      return false;
    }
  }
}
