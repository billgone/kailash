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

/**
 * SlotDriver composition helper — the standard four-step composition of acquire-with-snapshot
 * (2026-10-22 SPI full abstraction: the former {@code SlotDriver#acquireWithSnapshot} default body
 * was consolidated here, with all nine drivers delegating in one line so the logic exists in a
 * single copy).
 *
 * <p><b>Four-step order (fixed by the 2026-10-08 snapshot-as-template design D4)</b>: {@link
 * SlotDriver#acquire} builds the shell → {@link SlotDriver#restoreCrossNamespace(ShellRequest,
 * String)} (distribution admin step) → {@link SlotDriver#restoreCrossNamespace(SeedRequest,
 * String)} (distribution slot step) → if the seed is non-empty, continues with {@link
 * SlotDriver#provision} (snapshot as the base + seed on top). On failure at any step, {@link
 * SlotDriver#deprovision} tears down the shell before rethrowing — the failure self-cleanup
 * contract is the same as acquire (the engine's abort leg only deletes meta rows and does not
 * repeat deprovision).
 *
 * <p>Restore goes through the <b>cross</b> pair rather than the same pair — the distribution target
 * is a newly created empty resource whose structure must be rebuilt from the snapshot payload; only
 * the rollback endpoint (same namespace) goes through the same pair (carried separately by the
 * engine's {@code driverRestore}, not through this class).
 *
 * <p>Utility class, all static, stateless.
 */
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
  public static AcquireResult acquireWithSnapshotComposition(
      SlotDriver driver, ShellRequest req, SeedPayload payload, String snapshotRef) {
    AcquireResult out = driver.acquire(req);

    ShellRequest materialized =
        new ShellRequest(
            req.slotId(),
            out.resourceName(),
            out.credentials() == null ? null : out.credentials().username(),
            req.spec(),
            req.instance(),
            req.consumerSpec(),
            req.tenantId());
    SeedRequest seedReq = seedRequestOf(req, out);
    try {
      driver.restoreCrossNamespace(materialized, snapshotRef);
      driver.restoreCrossNamespace(seedReq, snapshotRef);
      if (payload != null) {
        driver.provision(seedReq, payload);
      }
    } catch (RuntimeException e) {
      driver.deprovision(materialized);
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
