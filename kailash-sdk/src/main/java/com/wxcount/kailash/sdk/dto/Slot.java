/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * slot resource isolation unit (the return value from the consumer's perspective).
 *
 * <p>One slot corresponds to an isolated instance of one category of infrastructure (ES: a
 * dedicated index; PG: a dedicated schema; hatchet: a dedicated tenant). slotId is globally unique
 * and never repeats across categories.
 *
 * @param slotId slot unique identifier
 * @param category resource category ("elasticsearch" / "postgresql" / "hatchet" etc., consistent
 *     with {@link com.wxcount.kailash.sdk.dto.SlotSpec#category()})
 * @param resourceName infrastructure instance identifier (ES: index name / PG: schema name /
 *     hatchet: tenant UUID / redis: the dbIndex as a decimal string such as "3" — parsed on the
 *     consumer side; the contract no longer carries a separate database field; redis-family
 *     three-category distinction (redis-pinned/ns delivery, workspace
 *     docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md §4): redis and redis-pinned are
 *     both dbIndex strings — the former connects directly and picks its own db, the latter is
 *     pinned via the proxy and cannot SELECT; redis-ns is the slotId itself — the physical prefix
 *     {@code 1|<slotId>|} never enters resourceName, and consumers only ever see logical keys)
 * @param connection structured connection base — the concrete {@link ResourceConnection} subclass
 *     of this category ({@code scheme}/{@code host}/{@code port} plus category-specific fields such
 *     as PG's {@code database}/{@code searchPath}). Written back by the driver at acquire,
 *     persisted as JSON in the slot row, returned as-is at every exit; consumers that do not use
 *     URLs read fields from here instead of parsing strings (slot-connection redesign design
 *     2026-11-24)
 * @param urls ready-to-use connection URLs, computed at the exit from connection + credentials and
 *     never persisted (key set per category, design §3.3: plain keys carry no credentials; {@code
 *     Auth}-suffixed keys embed them — userinfo for libpq/mysql/amqp/redis, query {@code
 *     user}/{@code password} for PG's {@code jdbcAuth}). Order-preserving unmodifiable map ({@code
 *     null} when the payload predates the field — Jackson deserialization of a missing field stays
 *     null); {@link #toString()} masks the {@code Auth} keys via {@link
 *     ConnectionUrls#maskAuthUrls(Map)} so the two records cannot drift
 * @param credentials connection credentials (ES/PG/redis fill the username+password group, hatchet
 *     fills the token group, see {@link SlotCredentials}; the redis-family three categories
 *     (redis/redis-pinned/redis-ns) are never null — the driver creates a dedicated ACL user per
 *     slot (shaped {@code slot-<slotId>}, not default), and consumers must connect with both
 *     username and password (single-argument AUTH authenticates as default and must fail, and the
 *     redis-pinned/ns proxy rejects single-argument AUTH outright); the historical shape of
 *     "passwordless instances returning null" is gone with the deployment ACL hardening — null
 *     remains only as the theoretical form for unauthenticated resources, and all first-party
 *     categories are non-null)
 * @param status current status (see {@link SlotStatus})
 * @param expiresAt slot deadline (acquire acceptance time + effective TTL; the timeout reaper
 *     reclaims the slot by it; serialized as an ISO-8601 string)
 * @param tenantId the tenant the slot belongs to (read-only; persisted at acquire as the
 *     requester's tenant — multitenancy and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §4; {@code
 *     null} = a ROOT platform-level acquire or a legacy row from before V014)
 * @param site the site the slot was placed on (read-only; a snapshot of the site of the instance
 *     selected by placement; {@code null} = PROVIDER pool delivery / no site dimension (ROOT, no
 *     sitePriority configured, unplaced legacy rows))
 * @param provider whether delivered from the PROVIDER shared pool (read-only; {@code true} = the
 *     consumer can tell it is using fallback resources, design §7. Boxed {@link Boolean} rather
 *     than a primitive — when an old payload lacks this field, deserialization yields {@code null}
 *     instead of blowing up (Jackson 3 fills a missing primitive with null; the default {@code
 *     FAIL_ON_NULL_FOR_PRIMITIVES} would throw outright; server-side assembly always sets a real
 *     value {@code true}/{@code false}, and {@code null} is only a legacy-contract compatibility
 *     shape)
 * @param instance sanitized description of the bound instance (no credentials). Assembled on the
 *     fly at the engine exit (not a persisted snapshot): the five registration fields
 *     (name/category/version/ endpoint/managementUrl) take the instance pool registration
 *     information at assembly time — after re-registration under the same name the exit takes the
 *     latest values; capacity is the in-row value (the capacity declared in the agent-side
 *     inventory, engine-checked {@code ≥ 1}); healthy/activeSlots do not reflect runtime state
 *     (healthy is always true — placement only picks healthy instances; activeSlots is always 0 —
 *     live counts belong to the instances list endpoint). Always null for instanceless categories
 *     such as demo and for unplaced legacy slots — Jackson deserialization yields null when the
 *     field is missing, compatible in both directions with old payloads/old clients. The nested
 *     {@code instance.endpoint} is the instance's registration-time management metadata, a
 *     different fact from this slot's {@code connection} (how the consumer connects)
 * @author kailash-sdk
 * @since 1.0
 */

@SuppressWarnings("PMD.ExcessiveParameterList")
public record Slot(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String slotId,
    String category,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String resourceName,
    ResourceConnection connection,
    Map<String, String> urls,
    SlotCredentials credentials,
    SlotStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt,
    String tenantId,
    String site,
    Boolean provider,
    InstanceDescriptor instance) {

  @SuppressWarnings("PMD.NullAssignment")
  public Slot {

    urls = urls == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(urls));
  }

  @Override
  public String toString() {

    return "Slot[slotId="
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
        + ", instance="
        + instance
        + "]";
  }
}
