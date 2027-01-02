/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import java.util.Collection;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.extern.slf4j.Slf4j;

/**
 * SlotDriver composition helper — the standard four-step composition of acquire-with-snapshot
 * (2026-10-22 SPI full abstraction: the former {@code SlotDriver#acquireWithSnapshot} default body
 * was consolidated here, with all nine drivers delegating in one line so the logic exists in a
 * single copy).
 *
 * <p><b>Four-step order</b>: {@link SlotDriver#acquire} builds the shell → {@link
 * SlotDriver#restoreCrossNamespace(ShellRequest, String)} (distribution admin step) → {@link
 * SlotDriver#restoreCrossNamespace(SeedRequest, String)} (distribution slot step) → if the seed is
 * non-empty, continues with {@link SlotDriver#provision} (snapshot as the base + seed on top). On
 * failure at any step, {@link SlotDriver#deprovision} first attempts to tear down the shell using
 * the materialized write-back resource name, then the original failure is rethrown. A cleanup
 * failure is logged and attached to the original failure as a suppressed exception unless both are
 * the same object. When cleanup also fails, an {@link AcquireCleanupFailure} marker carrying the
 * real write-back is attached so the agent can return it to the control plane for a later retry.
 *
 * <p>The engine's acquire abort may subsequently call {@link SlotDriver#deprovision} again using
 * the entity's current resource name. If acquire fails before write-back, the entity still carries
 * its placeholder name; whether that abort call tears anything down depends on the driver's
 * placeholder-name semantics. If the agent receives the recovery marker, it first persists the real
 * write-back before abort, so the retry uses the created resource identity rather than the
 * placeholder.
 *
 * <p>Restore goes through the <b>cross</b> pair rather than the same pair — the distribution target
 * is a newly created empty resource whose structure must be rebuilt from the snapshot payload; only
 * the rollback endpoint (same namespace) goes through the same pair (carried separately by the
 * engine's {@code driverRestore}, not through this class).
 *
 * <p>Utility class, all static, stateless.
 */
@Slf4j
public final class SlotDrivers {

  private SlotDrivers() {}

  /**
   * Slotted-resource free-slot pick (agent-only C2 Task 6a, engine de-driver): the single copy of
   * the placement-side slot algorithm for {@code resourceSlotCount > 0} categories — parse each
   * existing resourceName as a decimal slot number and return the smallest free slot in {@code [0,
   * slotCount)}.
   *
   * <p>Consumed by both the engine placement (assembleSlot reads {@code
   * SpecModule#resourceSlotCount()} — drivers left the engine image, the slot domain size is a
   * category-level contract fact reported by the sdk registration) and the redis driver's {@code
   * pickResourceSlot} override — one algorithm, one copy.
   *
   * <p>A non-numeric resourceName (data corruption) throws {@link NumberFormatException} fail-fast
   * — same contract as the redis driver's previous private implementation.
   *
   * @param existingResourceNames the instance's existing resource names (each expected to be a
   *     decimal slot number)
   * @param slotCount the category's slot domain size ({@code SpecModule#resourceSlotCount()});
   *     callers guarantee {@code > 0}
   * @return the picked free slot; empty when all slots are taken (defensive only — the engine's
   *     full-capacity verdict happens earlier in the capacity layer)
   */
  public static OptionalInt pickResourceSlot(
      Collection<String> existingResourceNames, int slotCount) {
    java.util.Set<Integer> used =
        existingResourceNames.stream().map(Integer::parseInt).collect(Collectors.toSet());
    return IntStream.range(0, slotCount).filter(i -> !used.contains(i)).findFirst();
  }

  /**
   * The shell request materialized from the acquire write-back (consolidated into this single SDK
   * source: the four-step composition below and the agent-side acquire cleanup used to hold one
   * identical constructor each). {@code resourceName}/{@code slotUsername} carry the write-back
   * final values; every other shell field is carried over from {@code req} unchanged.
   *
   * <p>Consumers: {@link #acquireWithSnapshotComposition} (restore/provision/deprovision locate the
   * resource by the final name) and the agent-side {@code AgentOperationExecutor} acquire cleanup
   * request (deprovisions the created resource when result serialization, result-size enforcement,
   * or snapshot-composition failure occurs).
   *
   * @param req the original shell request (slotId + shell parameters + placeholder resource name +
   *     instance handle)
   * @param out the acquire write-back (driver-final resourceName/credentials)
   * @return the materialized shell request (records are immutable — {@code req} is untouched)
   */
  public static ShellRequest shellRequestAfterAcquire(ShellRequest req, AcquireResult out) {

    return new ShellRequest(
        req.slotId(),
        out.resourceName(),
        out.credentials() == null ? null : out.credentials().username(),
        req.spec(),
        req.instance(),
        req.consumerSpec(),
        req.tenantId(),
        req.credentialGroupId(),
        req.poolAction(),
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAttempt(),
        req.poolNextSchema(),
        req.poolNextRole(),
        req.poolNextPassword());
  }

  /**
   * The four-step acquire-with-snapshot composition (the standard implementation body of each
   * driver's {@code acquireWithSnapshot}).
   *
   * @param driver the target driver (the composition steps call back into it)
   * @param req shell request (slotId + shell parameters + placeholder resource name + instance
   *     handle)
   * @param payload consumer content (may be null = no seed delta)
   * @param snapshotRef snapshot reference (the engine looks it up from the ka_snapshot row by the
   *     consumer-supplied snapshotId and passes it back)
   * @return write-back result (same semantics as {@link SlotDriver#acquire})
   */
  @SuppressWarnings(
      "PMD.CompareObjectsWithEquals")
  public static AcquireResult acquireWithSnapshotComposition(
      SlotDriver driver, ShellRequest req, SeedPayload payload, String snapshotRef) {
    AcquireResult out = driver.acquire(req);

    ShellRequest materialized = shellRequestAfterAcquire(req, out);
    SeedRequest seedReq = seedRequestOf(req, out);
    try {
      driver.restoreCrossNamespace(materialized, snapshotRef);
      driver.restoreCrossNamespace(seedReq, snapshotRef);
      if (payload != null) {
        driver.provision(seedReq, payload);
      }
    } catch (RuntimeException e) {
      try {
        driver.deprovision(materialized);
      } catch (RuntimeException cleanupEx) {
        log.error(
            "[slot-drivers] acquire-with-snapshot cleanup failed, slotId={}, category={},"
                + " resourceName={}",
            materialized.slotId(),
            driver.categoryId(),
            materialized.resourceName(),
            cleanupEx);
        if (cleanupEx != e) {
          e.addSuppressed(cleanupEx);
        }
        e.addSuppressed(new AcquireCleanupFailure(out));
      }
      throw e;
    }
    return out;
  }

  /**
   * Assembles the phase-two request from the shell request + the acquire write-back —
   * resourceName/credentials/connection come from the write-back final values (the connection the
   * driver itself returned at acquire, slot-connection redesign design 2026-11-24 §5); the instance
   * handle comes from the shell request (null for instanceless).
   *
   * @param req shell request (source of slotId + the instance handle)
   * @param out the acquire write-back (final resourceName/credentials/connection)
   * @return the phase-two request
   */
  private static SeedRequest seedRequestOf(ShellRequest req, AcquireResult out) {
    return new SeedRequest(
        req.slotId(),
        out.resourceName(),
        out.credentials(),
        out.connection(),
        req.instance(),
        req.tenantId());
  }
}
