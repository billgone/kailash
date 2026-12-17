/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.kailash.sdk.validation.NotWeakPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * create user request ({@code POST /api/users}, ROOT only): username + nickname + plaintext
 * password + role + optional tenant membership.
 *
 * <p>Validation (jakarta.validation, aligned with the {@link LoginRequest} pattern): the four
 * fields username/nickName/password/role are {@code @NotBlank} — empty strings/null/whitespace-only
 * are mapped to 400 by {@code GlobalExceptionHandler} ({@code wxcount.validation.failed}); password
 * additionally carries {@code @Size(min = 8)} (length) and {@code @NotWeakPassword} (top-100
 * weak-password blacklist, docs/superpowers/plans/2026-09-11-oss-release-overview.md D14 — long but
 * widely leaked passwords are intercepted at the same layer, mapped to 400 likewise). Role validity
 * (the three values ROOT/USER/AGENT) is business semantics and stays in the controller's role
 * parsing ({@code parseRole}, invalid values → 400).
 *
 * <p>{@code tenantId}/{@code agentPool} are optional (multitenant and placement design
 * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2.2 channel
 * 1); cross-field combination validity is business semantics validated in the service layer (400):
 * USER with {@code tenantId} (default = the default tenant), AGENT requires {@code agentPool}
 * (TENANT agents must carry a tenant, PROVIDER agents must not), ROOT forbidden both (platform
 * level), references to unregistered tenants rejected. {@code @Size} only guards against overlong
 * values (aligned with the column widths {@code ka_user.tenant_id VARCHAR(64)}/{@code agent_pool
 * VARCHAR(16)}).
 *
 * @param username username (unique across the whole database)
 * @param nickName nickname (unique across the whole database, {@code uk_ka_user_nick_name};
 *     blank/null → bean validation 400)
 * @param password plaintext password (at least 8 characters and not a weak password, intercepted by
 *     bean validation; the standard form assuming HTTPS at the transport layer)
 * @param role role name ({@code "ROOT"} / {@code "USER"} / {@code "AGENT"}, case-insensitive —
 *     normalized to an enum at the controller layer)
 * @param tenantId owning tenant (optional; USER defaults to the default tenant, AGENT may carry it
 *     only for the TENANT pool, ROOT must not carry it)
 * @param agentPool pool membership of AGENT accounts (optional; {@code "TENANT"} / {@code
 *     "PROVIDER"}, case-insensitive; only AGENT may carry it and it is mandatory for AGENT)
 * @author kailash-sdk
 * @since 1.0
 */
public record CreateUserRequest(
    @NotBlank
        @Size(max = LoginRequest.USERNAME_MAX_LENGTH, message = LoginRequest.USERNAME_MESSAGE)
        @Pattern(regexp = LoginRequest.USERNAME_PATTERN, message = LoginRequest.USERNAME_MESSAGE)
        String username,
    @NotBlank String nickName,
    @NotBlank @Size(min = 8) @NotWeakPassword String password,
    @NotBlank String role,
    @Size(max = 64) String tenantId,
    @Size(max = 16) String agentPool) {

  @Override
  public String toString() {
    return "CreateUserRequest[username="
        + username
        + ", nickName="
        + nickName
        + ", password="
        + (password == null ? null : "***")
        + ", role="
        + role
        + ", tenantId="
        + tenantId
        + ", agentPool="
        + agentPool
        + "]";
  }
}
