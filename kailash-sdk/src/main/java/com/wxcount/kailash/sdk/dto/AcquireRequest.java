/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * acquire request (spec + optional snapshotId + optional clientId + optional idempotencyKey; the
 * category is carried by the intrinsic discriminator field of the spec as the single source —
 * {@code spec.category()} — so the REST path no longer carries {@code {category}}: {@code POST
 * /api/slots}, eliminating the path/body dual-source mismatch).
 *
 * <p>spec is required: passing a spec with an empty seed means "acquire without provisioning" (the
 * state stays at ALLOCATED and a separate provision must follow); omitting spec is not supported.
 *
 * <p>{@code snapshotId} is optional (snapshot as template, 2026-10-08 design D4/D5): when non-null,
 * a successful acquire lands in the snapshot state — the engine replaces the bare acquire with
 * {@code driver.acquireWithSnapshot} (the standard implementation = {@code
 * SlotDrivers.acquireWithSnapshotComposition}, a four-step composition: build the shell + two
 * data-filling steps), and when the seed is non-empty the delta is inlined after the snapshot in a
 * fixed order (snapshot as the base + seed delta); the final state is always PROVISIONED (data
 * filled). The request validation chain (404 anti-enumeration → 403 owner → 409 PENDING → 400
 * category mismatch) is enforced by the engine-side facade.
 *
 * <p>{@code clientId} is optional (client-category affinity, multitenant placement design §6): when
 * non-null and the requester carries a tenant, the placement pipeline prefers the instance where
 * this client last acquired successfully (if that instance is available); <b>not a security
 * boundary</b> — it only affects placement preference. Validation (security review 2026-10-18
 * low-5; charset tightened 2026-11-28 to printable ASCII): at most 128 characters, printable ASCII
 * only ({@code @Size} + {@code @Pattern} allowing 0x20–0x7E — the previous Unicode-printable regexp
 * {@code \P{C}*} is rejected by the re engine of the generated Python client) — clientId goes
 * straight into the {@code ka_affinity} primary key (column width 128); overlong, control or
 * non-ASCII characters → 400.
 *
 * <p>{@code idempotencyKey} is optional (acquire idempotency, 2026-11-28 design): when non-null, an
 * active slot carrying the same (owner, category, key) is returned instead of creating a new one —
 * safe retry for lost responses. The key is bound while the slot lives and becomes reusable after
 * release/reclamation (no separate TTL). One key per logical acquisition: acquiring several slots
 * of the same category in one run requires distinct keys. Retries must resend the spec unchanged (a
 * different spec under the same key is a 400); to change parameters, use a new key or release the
 * bound slot first. Validation: 1-128 printable ASCII characters (shared with {@code clientId}'s
 * charset; control characters and non-ASCII are a 400).
 *
 * <p>Validation (jakarta.validation, aligned with the tangka-sdk {@code RegisterRequest} pattern):
 * spec must be present and non-null ({@code @NotNull}); when non-null, {@code @Valid} triggers
 * nested validation (e.g. the required fields of the concrete {@link SlotSpec} subclass of a
 * category — concrete subclasses live in the kailash-plugin-* modules, the sdk only holds the
 * abstract skeleton). Polymorphic deserialization of the spec goes through {@link SlotSpec}'s own
 * {@code category} discriminator field ({@code @JsonTypeInfo(property="category")}) and is
 * unrelated to this record.
 *
 * @param spec slot spec (oneOf, dispatched by the category discriminator field inside the spec;
 *     required)
 * @param snapshotId snapshot to restore from (nullable; when non-null see above — the snapshot must
 *     exist, belong to the current user (or ROOT), have its ref backfilled, and its category must
 *     match the spec)
 * @param whenFull admission policy when capacity is full (default {@link WhenFull#FAIL_FAST})
 * @param clientId caller-declared logical client identifier (nullable; multitenant and placement
 *     design kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §6 —
 *     client-category affinity key: the same client with the same category is routed back to the
 *     original instance when possible. <b>Not a security boundary</b>: it only affects placement
 *     preference; forging someone else's clientId can only steal the affinity preference within the
 *     same tenant and never affects any permission decision; runners sharing one account must use
 *     distinct clientIds. Validation: at most 128 printable ASCII characters (see the class
 *     javadoc); the six-language client javadoc mirrors this semantics)
 * @param idempotencyKey acquire idempotency key (nullable; when non-null see above — a live slot
 *     already bound to the same (owner, category, key) is returned instead of creating a new one;
 *     validation 1-128 printable ASCII characters, shared with {@code clientId}'s charset)
 * @author kailash-sdk
 * @since 1.0
 */
public record AcquireRequest(
    @NotNull @Valid SlotSpec spec,
    @JsonProperty("snapshotId") String snapshotId,
    @JsonProperty("whenFull") WhenFull whenFull,
    @JsonProperty("clientId")
        @Size(max = 128)
        @Pattern(
            regexp = "[\\x20-\\x7E]*",
            message = "must contain only printable ASCII characters")
        String clientId,
    @JsonProperty("idempotencyKey")
        @Size(min = 1, max = 128)
        @Pattern(
            regexp = "[\\x20-\\x7E]*",
            message = "must contain only printable ASCII characters")
        String idempotencyKey) {

  /**
   * Compatibility convenience constructor: spec-only requests default to snapshotId=null +
   * FAIL_FAST + no affinity and no idempotency key (existing callers/tests untouched).
   */
  public AcquireRequest(SlotSpec spec) {
    this(spec, null, WhenFull.FAIL_FAST, null, null);
  }

  /**
   * Compatibility convenience constructor: spec + whenFull policy, defaulting to snapshotId=null
   * and no affinity and no idempotency key (direct call point of the old three-component canonical
   * form — e.g. the MCP tool surface).
   */
  public AcquireRequest(SlotSpec spec, WhenFull whenFull) {
    this(spec, null, whenFull, null, null);
  }

  /**
   * Compatibility convenience constructor: spec + snapshotId + whenFull policy (direct call point
   * of the old three-component canonical form), defaulting to no affinity and no idempotency key.
   */
  public AcquireRequest(SlotSpec spec, String snapshotId, WhenFull whenFull) {
    this(spec, snapshotId, whenFull, null, null);
  }

  /**
   * Compatibility convenience constructor: the previous four-component canonical form (spec +
   * snapshotId + whenFull + clientId), defaulting to idempotencyKey=null (existing four-argument
   * call sites stay untouched; new callers pass the idempotency key as the fifth component).
   */
  public AcquireRequest(SlotSpec spec, String snapshotId, WhenFull whenFull, String clientId) {
    this(spec, snapshotId, whenFull, clientId, null);
  }
}
