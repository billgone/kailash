/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * slot list view (an item of the {@code GET /api/slots} response —
 * kailash/docs/superpowers/specs/2026-09-02-kailash-simple-ui-design.md §2).
 *
 * <p>A list/batch view that omits the {@code instance} field; otherwise the full {@link Slot} field
 * set (including {@code connection}/{@code urls}, the slot-connection redesign replacements of the
 * former endpoint/managementUrl/channelPrefix trio), plus the owner pair of identifiers + creation
 * time + the caller pair — the list-specific DTO so the single-slot contract stays a separate
 * shape.
 *
 * <p>instance is deliberately not assembled: per-row list assembly would require a per-row lookup
 * in the instance registry, which is expensive; instance is assembled on the fly only at the
 * single-slot query exit — app-side {@code SlotService.toSlot} looks up {@code ka_instance} on the
 * fly by {@code instanceName} and stitches it in, while list assembly (app-side {@code
 * SlotQueryService.toView}) is pure field mapping plus the plugin {@code urlsOf} computation (the
 * same exit-time URL computation as everywhere else — never persisted) and does no assembly.
 *
 * @param slotId slot unique identifier
 * @param category resource category
 * @param resourceName infrastructure instance identifier (redis-family three-category distinction:
 *     redis/redis-pinned are dbIndex strings, redis-ns is the slotId itself — same policy as {@link
 *     Slot#resourceName})
 * @param connection structured connection base — same contract as {@link Slot#connection()} (the
 *     concrete {@link ResourceConnection} subclass; driver write-back, persisted in the slot row,
 *     returned as-is). Nullable in one real shape: the list exit passes an ALLOCATING in-flight row
 *     (driver IO has not written the connection back yet) through with the {@code connection} key
 *     <b>omitted</b> from the JSON response ({@code NON_NULL} on the component — a missing
 *     non-required field signals "still being acquired"; a serialized {@code null} would contradict
 *     the published schema, which types the field as a {@code $ref}, not a nullable union) with
 *     empty {@code urls} instead of failing the whole page (2026-11-28 list-exit leniency); the
 *     single-slot exit fail-fasts on a missing connection instead, and a non-ALLOCATING row without
 *     connection is engine-side data corruption (fail-fast, never passed through)
 * @param urls ready-to-use connection URLs computed at the exit from connection + credentials —
 *     same contract as {@link Slot#urls()}: order-preserving unmodifiable map, plain keys carry no
 *     credentials, {@code Auth}-suffixed keys embed them, {@code null} when the payload predates
 *     the field; {@link #toString()} masks the {@code Auth} keys via {@link
 *     ConnectionUrls#maskAuthUrls(Map)} so the two records cannot drift
 * @param credentials connection credentials (redis is never null — per-slot ACL user {@code
 *     slot-<slotId>}, consumers connect with both username and password; the historical shape of
 *     "passwordless instances returning null" is gone with the deployment ACL hardening, same
 *     policy as {@link Slot#credentials})
 * @param status current status
 * @param expiresAt slot deadline
 * @param tenantId the tenant the slot belongs to (read-only; {@code null} = a ROOT platform-level
 *     acquire or a legacy row from before V014 — same policy as {@link Slot#tenantId}, multitenancy
 *     and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §4)
 * @param site the site the slot was placed on (read-only; {@code null} = PROVIDER pool delivery /
 *     no site dimension / unplaced legacy rows — same policy as {@link Slot#site})
 * @param provider whether delivered from the PROVIDER shared pool (read-only; {@code true} = the
 *     consumer can tell it is using fallback resources — same policy as {@link Slot#provider},
 *     design §7; boxed {@link Boolean} for the same reason as there — a missing field in an old
 *     payload deserializes to {@code null} without blowing up, and server-side assembly always sets
 *     a real value)
 * @param ownerUsername owner username (null for legacy slots without an owner; the UI renders "-")
 * @param ownerNickName owner nickname (for the owner column display; null when the owner is null)
 * @param callerApp caller application (an audit side field — who acquired this slot)
 * @param callerRun caller run identifier (an audit side field — which run acquired it)
 * @param createdAt creation time (acquire acceptance time)
 * @author kailash-sdk
 * @since 1.0
 */

@SuppressWarnings("PMD.ExcessiveParameterList")
public record SlotView(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String slotId,
    String category,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String resourceName,

    @JsonInclude(JsonInclude.Include.NON_NULL) ResourceConnection connection,
    Map<String, String> urls,
    SlotCredentials credentials,
    SlotStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt,
    String tenantId,
    String site,
    Boolean provider,
    String ownerUsername,
    String ownerNickName,
    String callerApp,
    String callerRun,
    Instant createdAt) {

  @SuppressWarnings("PMD.NullAssignment")
  public SlotView {

    urls = urls == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(urls));
  }

  @Override
  public String toString() {

    return "SlotView[slotId="
        + slotId
        + ", category="
        + category
        + ", resourceName="
        + resourceName
        + ", connection="
        + connection
        + ", urls="
        + ConnectionUrls.maskAuthUrls(urls)
        + ", credentials="
        + credentials
        + ", status="
        + status
        + ", expiresAt="
        + expiresAt
        + ", tenantId="
        + tenantId
        + ", site="
        + site
        + ", provider="
        + provider
        + ", ownerUsername="
        + ownerUsername
        + ", ownerNickName="
        + ownerNickName
        + ", callerApp="
        + callerApp
        + ", callerRun="
        + callerRun
        + ", createdAt="
        + createdAt
        + "]";
  }
}
