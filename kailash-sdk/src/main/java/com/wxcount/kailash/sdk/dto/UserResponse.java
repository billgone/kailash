/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * User view (an item of the {@code GET /api/users} response / the body of {@code POST /api/users} /
 * the body of {@code GET /api/users/me}).
 *
 * <p><b>Never contains {@code passwordHash}/{@code password}</b>
 * (kailash/docs/superpowers/specs/2026-09-02-kailash-simple-auth-design.md §2 — the password hash
 * is a server-side secret and never leaves the API surface). This record's field set is a
 * deliberately narrowed contract: it exposes only the
 * id/username/nickName/role/tenantId/agentPool/createdAt seven non-sensitive fields.
 *
 * @param id user id (ka_user.id, a 21-character nanoID string — since M3-P1 the local DB id and the
 *     externally issued IAM id share the same shape)
 * @param username username
 * @param nickName nickname (a 2026-09-02 Task 6b
 *     (kailash/docs/superpowers/plans/2026-09-02-kailash-simple-auth.md) increment)
 * @param role role name ({@code "ROOT"} administrator / {@code "USER"} regular user / {@code
 *     "AGENT"} data-plane service account)
 * @param tenantId the tenant the user belongs to (multitenancy and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2.1;
 *     {@code null} = ROOT/platform-level or an external directory user — the directory carries no
 *     kailash tenant semantics)
 * @param agentPool the pool the AGENT account belongs to ({@code "TENANT"} / {@code "PROVIDER"};
 *     {@code null} for non-AGENT accounts)
 * @param createdAt creation time
 * @author kailash-sdk
 * @since 1.0
 */
public record UserResponse(
    @JsonProperty("id") String id,
    @JsonProperty("username") String username,
    @JsonProperty("nickName") String nickName,
    @JsonProperty("role") String role,
    @JsonProperty("tenantId") String tenantId,
    @JsonProperty("agentPool") String agentPool,
    @JsonProperty("createdAt") Instant createdAt) {}
