/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.Collection;

/**
 * The business methods for slot operations — the parent interface shared by {@link SlotDriver} and
 * AgentKernel (2026-11-21 agent-only topology design §4 "contract layering").
 *
 * <p>Why this parent interface exists: the engine calls the dispatcher (the {@link SlotDriver}
 * implementation) → the dispatcher passes the call through to the agent kernel (the AgentKernel
 * implementation) → the agent kernel calls the real driver — all three layers carry the same set of
 * business methods. Having both {@link SlotDriver} and AgentKernel extend this interface pins the
 * method signatures at compile time: if either side changes a signature, the other side fails to
 * compile immediately instead of drifting silently.
 *
 * <p>This interface carries the business methods: the methods that act on a slot
 * (acquire/provision/deprovision/snapshot/restore/probe) plus the instance-level reconciliation
 * {@link #reconcile} (redis-pinned/ns delivery decisions 32/33; in this interface since the
 * 2026-11-24 merge — under the agent-only topology its execution happens on the owning agent (the
 * engine image has zero drivers and zero admin credentials), so it must travel the
 * dispatcher→kernel→driver chain with the same signature, hence the same layer as probe rather than
 * staying on {@link SlotDriver}). The category static metadata methods ({@code categoryId} / {@code
 * supportedVersions} / {@code maxCapacity} etc., describing the properties of the driver's
 * category, unrelated to "acting on a slot") stay on {@link SlotDriver}; the two {@code
 * restoreCrossNamespace} overloads also stay on {@link SlotDriver} — they are only chained inside
 * the acquireWithSnapshot composition path, the engine never calls them cross-process on their own,
 * so they need not join the shared signature set.
 */
public interface SlotOperations {

  /**
   * Shell building (phase one, admin credentials): DROP the old resource and CREATE an empty
   * resource shell, create role/user/policy/vhost — content (seed/structure) is out of scope for
   * this method.
   *
   * <p><b>Failure self-cleanup contract</b>: before throwing, the driver must tear down any
   * half-built resources it already created on the infra — the engine-side transaction rollback can
   * only undo rows in the meta DB, not resources already created on the infra (index/schema/db
   * contents etc.); this contract closes that side-effect gap.
   *
   * @param req shell request (slotId + shell parameters + placeholder resource name + instance
   *     handle — the sole entry point for admin credentials)
   * @return write-back result (credentials + final resourceName); throwing = acquire failure, and
   *     the engine writes back nothing
   */
  AcquireResult acquire(ShellRequest req);

  /**
   * Acquire while restoring a snapshot (when the acquire request carries a snapshotId, the engine
   * calls this method instead of {@link #acquire(ShellRequest)}).
   *
   * <p><b>The standard implementation is a one-line delegation</b> to {@link
   * SlotDrivers#acquireWithSnapshotComposition} (the composition path: {@link
   * #acquire(ShellRequest)} builds the shell → {@link
   * SlotDriver#restoreCrossNamespace(ShellRequest, String)} (admin step) → {@link
   * SlotDriver#restoreCrossNamespace(SeedRequest, String)} (slot step) → if the seed is non-empty
   * ({@code payload != null}), continues with {@link #provision(SeedRequest, SeedPayload)} — the
   * 2026-10-08 snapshot-as-template design D4 fixes the order: snapshot as the base + seed on top.
   * On failure at any step, {@link #deprovision(ShellRequest)} tears down the shell before
   * rethrowing — the failure self-cleanup contract is the same as acquire). Drivers that can do it
   * in one step (e.g. LVM volume clones — cloning directly from the snapshot into a resource that
   * already contains data) may truly override this and skip the composition steps.
   *
   * <p>The SeedRequest of the two restore steps is assembled from the write-back result
   * (resourceName/credentials use the acquire final values; the endpoint comes from the instance
   * handle).
   *
   * @param req shell request
   * @param payload consumer content (may be null = no seed delta)
   * @param snapshotRef snapshot reference (the engine looks it up from the ka_snapshot row by the
   *     consumer-supplied snapshotId and passes it back; PENDING rows with the ref not yet filled
   *     are rejected with 409 on the engine side and never reach this method)
   * @return write-back result (same semantics as {@link #acquire(ShellRequest)})
   */
  AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String snapshotRef);

  /**
   * Seed loading / structure building (phase two, slot credentials): executes consumer content on
   * the already built resource shell using the slot's own credentials — creates indexes
   * (idempotently, if {@code payload} carries structures) + loads seeds (if any). When {@code
   * payload} is {@code null}, nothing is executed (the no-op decision belongs to the engine — the
   * translator produces null for empty seeds).
   *
   * <p><b>Invocation-count contract (guaranteed by the engine)</b>: this method is called at most
   * once per slot, and only three mutually exclusive paths can reach it — ① the engine's follow-up
   * provision after a bare acquire: the driver first returns the built shell, the engine persists
   * the real resourceName/credentials/connection onto the ALLOCATING row, and then calls this
   * method unless the driver declares {@link SlotDriver#performsInlineSeedProvision()}; ② the
   * provision endpoint: called separately by the consumer while the slot is in ALLOCATED (the
   * payload is re-translated from the persisted spec), flipping to PROVISIONED on success; ③ the
   * acquire-with-snapshot composition (2026-10-08 design D4): when the request carries a snapshotId
   * and the seed is non-empty, the composition calls this method right after the snapshot restore
   * completes (snapshot as the base + seed on top, order fixed), and the engine does not call it a
   * second time. A slot whose acquire carried a non-empty seed is already PROVISIONED, while the
   * provision endpoint accepts only ALLOCATED — calling again on PROVISIONED is rejected with 409
   * {@code SLOT_STATE_CONFLICT} on the engine side and never reaches this method.
   *
   * <p><b>Connection identity contract</b>: content execution must build its connection with {@link
   * SeedRequest#slotCredentials()} (the slot's own credentials) + {@link SeedRequest#connection()}.
   * The single exception since 2026-10-16 m6: when cluster-global objects are declared (e.g. an es
   * index template), the driver performs a <b>trusted on-behalf installation</b> via the admin
   * channel of {@link SeedRequest#instance()} — before installation the driver validates the
   * content to lock the namespace to this group, and an out-of-scope declaration is a 400; consumer
   * content is never executed with admin privileges.
   *
   * @param req seed request (resourceName locates the resource + slot credentials + instance
   *     address + the m6 on-behalf installation handle)
   * @param payload consumer content (each plugin's {@code XxxSeedPayload} subclass; may be null =
   *     no content)
   */
  void provision(SeedRequest req, SeedPayload payload);

  /**
   * Tears down a slot (called by the engine on release / timeout reclamation / sweeper
   * reconciliation / provision failure cleanup): removes the underlying resources held by the slot
   * — most categories delete the resource itself (e.g. pg/mysql drop schema/database, es deletes
   * the index, minio deletes the bucket, hatchet deletes the tenant, chrome destroys the context),
   * while slotted categories only clear data and keep the resource slot for reuse (e.g. redis
   * flushDB). The exact form is defined by each driver.
   *
   * <p><b>Idempotency contract</b>: repeated calls against already torn down / already nonexistent
   * underlying resources must return successfully (no-op semantics) and must not throw — e.g.
   * deleting an es index: an already nonexistent index counts as successful teardown. The engine's
   * failure retries and the sweeper reconciliation loop will call this method repeatedly for slots
   * stuck in RELEASING; idempotency is the precondition for safe repeated execution.
   *
   * @param req shell request (the admin credential entry point; resourceName is the slot's final
   *     resource name)
   */
  void deprovision(ShellRequest req);

  /**
   * Cleans up a pooled resource and returns the next-generation connection. RECYCLE must return an
   * {@link AcquireResult} matching the requested identity triple and next-generation identity;
   * REVOKE/DISCARD return {@code null}. The default implementation supports REVOKE only; RECYCLE
   * and DISCARD must be implemented explicitly by the category and must not silently use ordinary
   * cleanup.
   *
   * @param req shell request carrying poolAction and the pool resource identity
   * @return next-generation result for RECYCLE; {@code null} for REVOKE/DISCARD
   */
  default AcquireResult deprovisionPool(ShellRequest req) {
    if (req.poolAction() == PoolAction.RECYCLE || req.poolAction() == PoolAction.DISCARD) {
      throw new SystemException(
          SlotErrorCode.POOL_ACTION_UNSUPPORTED,
          "category does not implement pooled " + req.poolAction());
    }
    deprovision(req);
    return null;
  }

  /**
   * Takes a snapshot of a slot (admin credentials, pure read), returning a snapshot reference (e.g.
   * an ES snapshot name / JSON dump location).
   *
   * <p><b>Reference flow contract</b>: the return value is persisted by the engine into the
   * snapshotRef column of the ka_snapshot row (the row's primary key is snapshotId); consumers hold
   * only the snapshotId, never this reference directly. At restore time the engine looks up the
   * row's reference by the consumer-supplied snapshotId and passes it back as the snapshotRef
   * parameter of the restore methods — what the driver receives at restore is exactly this method's
   * return value.
   *
   * <p>Categories that deliberately do not support snapshots (e.g. chrome) throw {@link
   * UnsupportedOperationException} — this exception is a legitimate contract form (same family as
   * the UOE semantics of {@link #probeLogs}).
   *
   * @param req shell request (all read commands are hardcoded in driver source — the only thing a
   *     consumer can influence is "which slot's own resource to read")
   * @return the snapshot reference
   */
  String snapshot(ShellRequest req);

  /**
   * Same-namespace rollback — <b>admin step</b> (phase one): resets this slot's own data plane to
   * the snapshot point (moves snapshot data stored by kailash itself; all commands are hardcoded),
   * e.g. pg/mysql TRUNCATE/DELETE cleanup, redis FLUSHDB. Consumer content is out of scope for this
   * method (ShellRequest has no content fields).
   *
   * <p><b>Explicit declaration of "no such step"</b>: if this category's rollback has no admin step
   * (e.g. es/minio complete their data reset in the slot step) → write an empty method body with a
   * comment (the explicit form after full SPI abstraction, see the interface javadoc "default
   * evolution principle"). The engine's rollback always calls this method first, then {@link
   * #restoreSameNamespace(SeedRequest, String)}.
   *
   * <p>This method is called only for <b>same namespace</b> rollback (the restore endpoint — the
   * engine locks the target slot by the snapshot row's slotId, structurally the same slot) and does
   * not handle cross-namespace distribution (that is the job of {@link
   * SlotDriver#restoreCrossNamespace(ShellRequest, String)}).
   *
   * @param req shell request
   * @param snapshotRef snapshot reference — the return value of {@link #snapshot(ShellRequest)},
   *     looked up by the engine from the ka_snapshot row by snapshotId and passed back
   */
  void restoreSameNamespace(ShellRequest req, String snapshotRef);

  /**
   * Same-namespace rollback — <b>slot step</b> (phase two): structure rebuilding and data loading
   * execute with slot credentials, e.g. es rebuilding indexes from the snapshot's indexConfig +
   * reloading documents, minio re-putting objects, rabbitmq AMQP topology declarations. The
   * structure source is the snapshot payload itself (self-contained, no external spec needed).
   *
   * <p><b>Explicit declaration of "no such step"</b>: if this category's rollback has only an admin
   * step (e.g. pg/mysql/redis data resets, which move snapshot data stored by kailash itself) →
   * write an empty method body with a comment. The engine's rollback always calls {@link
   * #restoreSameNamespace(ShellRequest, String)} first, then this method.
   *
   * @param req seed request (slot credentials + resourceName locates the resource)
   * @param snapshotRef snapshot reference (same as {@link #restoreSameNamespace(ShellRequest,
   *     String)})
   */
  void restoreSameNamespace(SeedRequest req, String snapshotRef);

  /**
   * probe: slot health probe (called by the engine on demand via the probe read-only endpoints).
   *
   * <p>Failures come in two distinct tiers: ① infra-side failure/unreachability (broken connection,
   * bad command, etc.) — return an unhealthy result (DOWN etc.), <b>do not throw</b>, and carry the
   * real failure reason in detail; ② the probe target cannot be resolved (the slot's bound instance
   * is unregistered, or there is no bound instance) — the {@link InternalErrorException} <b>must
   * propagate</b> and must not be swallowed into an unhealthy result. The tiers must not be mixed:
   * the former means "the resource is unhealthy", the latter means "the probe itself cannot
   * execute" — the latter's ISE is handled by the engine per the existing slot disposition
   * semantics (persisted as FAILED, retried next round; instance pool design
   * kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §5.3); swallowing it
   * into unhealthy would disguise operational damage as ordinary ill health.
   *
   * @param slot the slot to probe ({@code slot.instance()} is a redacted descriptor — instance
   *     resolution goes through {@code InstanceCatalog}; admin credentials serve only this
   *     read-only probe and never enter lifecycle methods)
   * @return health probe result (health status + detail)
   * @throws InternalErrorException the probe target cannot be resolved (instance unregistered / no
   *     bound instance) — propagate it for upper-layer disposition; implementations must not catch
   *     and swallow it
   */
  ProbeResult.HealthProbe probeHealth(Slot slot);

  /**
   * probe: slot log probe (pagination + search, called by the engine on demand via the probe
   * read-only endpoints). Most existing implementations return an empty page (log collection not
   * wired up) or a bounded page; categories that deliberately do not support logs (e.g. chrome)
   * throw {@link UnsupportedOperationException} — this exception is a legitimate contract form, and
   * the engine does not intercept it specially (it is mapped into an error response for the caller
   * by the global exception handling).
   *
   * @param req shell request (admin channel, read-only — the log probe is addressed by slotId and
   *     involves no consumer content)
   * @param page page number (0-based)
   * @param size entries per page
   * @param query search keyword (null/empty = no filtering; existing implementations generally
   *     ignore it)
   * @return log probe result (total count + current page entries)
   */
  ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query);

  /**
   * probe: slot data statistics (called by the engine on demand via the probe read-only endpoints).
   * Two failure semantics coexist (recorded faithfully, not forcibly unified): the sentinel school
   * (redis/es/minio/mysql/ chrome/rabbitmq) — on infra-side failure it logs a warn for the record
   * and returns sentinel values (docCount = -1, sizeBytes = {@code "unknown"}, extra empty); the
   * rethrow school (pg/hatchet) — on failure it throws directly and lets upper layers dispose.
   * Instance resolution failure ({@link InternalErrorException}) has the same semantics in both
   * schools: always propagate, never swallowed into sentinel values. Callers (the engine and the
   * UI) must be able to handle both failure forms.
   *
   * @param slot the slot to gather statistics for (instance resolution same as {@link #probeHealth}
   *     — the catalog serves only read-only probes)
   * @return stats probe result (docCount/sizeBytes/extra — the metrics differ per category;
   *     semantics are defined by each implementation)
   */
  ProbeResult.StatsProbe probeStats(Slot slot);

  /**
   * Instance-level reconciliation: the engine runs it <b>once at startup plus periodically</b>
   * (period configurable), hands "all non-deleted slot rows of the instance" to the driver, and the
   * driver checks the infrastructure (routes / ACL / resource slots) and then <b>reports missing
   * resources + cleans orphans + idempotently restores the auxiliary account</b>, packing the facts
   * into {@link ReconcileResult} and returning them (redis-pinned/ns delivery decisions 32/33, spec
   * §10.2 — spec = workspace docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md).
   *
   * <p><b>Execution topology (agent-only, 2026-11-24 merge)</b>: the reconciling IO (Camellia route
   * management plane, ACL backend, auxiliary account) executes <b>on the owning agent</b> — the
   * engine image carries no drivers and no admin credentials, so the engine scheduler dispatches
   * this call through the resolver to the instance's owning agent (dispatcher → kernel → real
   * driver), the same chain as the probe methods; the {@code instance} handle arrives at the driver
   * enriched agent-side (admin credentials come from the agent's local instance catalog, never over
   * the wire).
   *
   * <p><b>default = explicitly unsupported</b> (a capability-declaration default, see the {@link
   * SlotDriver} javadoc "default-method evolution principle"): throws {@link
   * InternalErrorException} ({@code sys.illegal_state} 500). Existing drivers need zero changes —
   * not overriding means the category has no reconciliation capability; the redis-pinned / redis-ns
   * drivers override with an implementation. Unlike the designed-unsupported UOE contract forms
   * (chrome logs — engine translates to 501), reconcile has no client-facing surface: the only
   * callers are the engine scheduler and the agent RECONCILE op, both driven by the engine's
   * reconcile category list, so hitting this default means that list names a category whose driver
   * lacks the capability — an internal wiring error, not a client-visible "unsupported".
   *
   * <p><b>Idempotency semantics</b>: repeated executions yield identical results — orphan cleanup
   * (route DELETE, ACL deletion) and auxiliary-account restoration (idempotent reset with
   * restricted privileges + minimal grants) are both designed as idempotent operations: whatever
   * the previous round cleaned shows up as "gone" when the next round checks again, producing no
   * duplicate side effects. The engine's periodic loop calls this method repeatedly; idempotency is
   * the precondition for safe repeated execution (same as the idempotency contract of {@link
   * #deprovision}).
   *
   * <p><b>FAILED semantics (responsibility boundary)</b>: the driver <b>only reports, never changes
   * slot status directly</b> — {@code ReconcileResult.missingResourceSlotIds()} reports "active
   * slots whose underlying resource is gone", and the engine performs a conditional database update
   * per slotId setting FAILED ({@code UPDATE ... SET status='FAILED' WHERE slot_id=? AND status IN
   * ('ALLOCATED','PROVISIONED')} — only these two states can be set; 0 rows affected = the status
   * was already changed by a concurrent process and the engine gives up this update). Active slots
   * missing their resource are only reported, <b>slot credentials are not rebuilt</b> (rebuilding
   * after credential loss is outside reconciliation duties; consumers should re-acquire).
   *
   * <p><b>Lock requirements (racing boundary with acquire/release, decision 32 single writer)</b>:
   * the engine guarantees that on the same instance reconcile is mutually exclusive with
   * acquire/release (serialized per instance, a single writer for file operations and status
   * changes) — the mutual exclusion is carried by the engine's <b>instance lock</b>: {@code
   * RouteReconcileScheduler}'s "read slot rows → reconcile → consume" as a whole shares the same
   * per-instance {@code ReentrantReadWriteLock} with each driver IO section of {@code SlotFacade}
   * (acquire/release/deprovision) (an in-process registry, key = category + instanceName: reconcile
   * holds the write lock, acquire/release/deprovision hold the read lock — slot operations are not
   * mutually exclusive with each other, only with reconcile) — the driver performs cleanup under
   * the assumption of "exclusive write access to the instance", without needing its own
   * cross-process lock; an ownership protocol for multiple kailash instances co-managing one infra
   * is outside this SPI's scope (tracked in workspace docs/18).
   *
   * <p><b>Exception semantics (anti-mistaken-deletion)</b>: if reading <b>any</b> data source
   * reconciliation depends on (the Camellia route management plane, the backend ACL, the DB) fails,
   * this method <b>must throw to abort the round</b> and must not return partial results — the
   * engine taking an incomplete survival list and deleting "whatever is not on the list" would
   * delete by mistake. Throwing = zero cleanup this round, retry next round; "orphan data" cleanup
   * follows the same anti-mistaken-deletion rule (e.g. a slotted resource is only cleaned when the
   * slot number is not occupied by another active slot).
   *
   * @param instance handle of the instance to reconcile (engine-side form carries routing fields
   *     only; the executing side enriches it with admin credentials from its local catalog)
   * @param slots <b>all non-deleted</b> slot rows of the instance — the anti-mistaken-deletion set:
   *     infrastructure objects not in it (routes / ACL users) are treated as orphans and cleanable;
   *     an empty set = the instance has no undeleted slots and all infrastructure objects are
   *     judged as orphans
   * @return reconciliation facts (the missing list + the list cleaned this round + whether the
   *     auxiliary account was restored)
   * @throws InternalErrorException this category does not support reconciliation (the default
   *     behavior — engine reconcile list misconfigured beyond driver capability)
   */
  default ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    throw new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "driver of category '"
            + (instance == null ? "<unknown>" : instance.category())
            + "' does not support reconcile");
  }
}
