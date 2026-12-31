/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.auth;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;

/**
 * Request-scoped authentication context (ThreadLocal) — the main path is {@link #set} after
 * AuthFilter authenticates (scheduling threads with the system identity, the relay IT filter, and
 * test assemblies also write directly, see {@link #set}); at the end of the request, {@code
 * finally} {@link #clear()} (preventing ThreadLocal leaks across thread reuse, aligned with the
 * tangka {@code UserContext} pattern).
 *
 * <p><b>no fallback</b>: {@link #get()} unset (called outside the filter / authentication missing)
 * → fail fast with 401, never returns {@code null} — missing authentication is a programming or
 * configuration error; returning null would push the problem downstream as an NPE.
 *
 * <p><b>Why in the sdk rather than the engine</b> (decided by the user 2026-09-02): the sdk's own
 * contract surface references this vocabulary at compile time (e.g. {@code UserApi} method
 * signatures take a {@link UserRole} and their javadoc speaks in AuthContext terms), while the sdk
 * cannot depend on the engine (dependency direction sdk ← engine) — the authentication context is
 * an "authorization contract shared by the sdk api layer and the engine", so it lives in the sdk
 * (the sdk already hosts {@code CredentialGroupMembership} and other runtime common pieces as
 * precedent). Historically plugin-driver main code also consumed it (the ROOT check of the hatchet
 * admin REST endpoint); that consumer was removed together with the hatchet admin endpoint
 * (2026-11-25).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class AuthContext {

  /**
   * The current user quadruple (written by AuthFilter after successful authentication).
   *
   * <p>{@code userId} is a String (dual-mode authentication, M3): in local mode it is ka_user.id (a
   * 21-character nanoID string; after the V007 retype it shares the same shape as the external
   * mode), and in external IAM mode it is the externally issued user id (a nanoID, 21-character
   * string) — both modes carry the same type, and consumers are unaware of the mode.
   *
   * <p>{@code tenantId} is the requester's owning tenant (multitenant and placement design
   * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2.2 three
   * channels): in local mode = the {@code ka_user.tenant_id} column; in external mode = tenant
   * claim mapping (machine flows without a claim → the default tenant); {@code null} = a
   * platform-level identity (ROOT / PROVIDER agent / cdp-relay service account). <b>Consumers must
   * obtain the effective tenant via {@code Authz#tenantOf} (engine)</b> — ROOT is always
   * platform-level and is never narrowed by this field carrying a value.
   */
  public record CurrentUser(String userId, String username, UserRole role, String tenantId) {}

  private static final ThreadLocal<CurrentUser> STORE = new ThreadLocal<>();

  private AuthContext() {}

  /**
   * Sets the current user (platform-level form).
   *
   * <p>Writers: internal system paths (scheduling threads running with the system identity — the
   * SlotTimeoutSweeper's timeout reclamation must pass the owner check) and various test assemblies
   * — these identities carry <b>no tenant semantics</b>, so {@code tenantId} is always {@code
   * null}. The request main path with a tenant uses {@link #set(CurrentUser)} (the whole quadruple
   * produced by the authentication provider is written in one shot, avoiding field splitting);
   * tests that need a tenant construct {@code new CurrentUser(...)} and go through the same entry
   * point.
   *
   * @param userId user id (String — in local mode the 21-character nanoID string of ka_user.id, in
   *     external IAM mode the externally issued id)
   * @param username username
   * @param role role
   */
  public static void set(String userId, String username, UserRole role) {
    STORE.set(new CurrentUser(userId, username, role, null));
  }

  /**
   * Sets the current user (written whole).
   *
   * <p>Used by the request main path: AuthFilter writes the {@link CurrentUser} produced by the
   * authentication provider as-is (including {@code tenantId}). Scheduling threads with the system
   * identity and tenant-less test assemblies use the three-argument overload {@link #set(String,
   * String, UserRole)}.
   *
   * @param current the current user quadruple
   */
  public static void set(CurrentUser current) {
    STORE.set(current);
  }

  /**
   * Returns the current user.
   *
   * @return the current user quadruple
   * @throws UnauthorizedException unset (called outside the filter / authentication missing) → fail
   *     fast with 401 (no fallback, never returns null)
   */
  public static CurrentUser get() {
    CurrentUser current = STORE.get();
    if (current == null) {
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    return current;
  }

  /**
   * Clears the context (must be called at the end of the request, preventing ThreadLocal leaks
   * across thread reuse).
   */
  public static void clear() {
    STORE.remove();
  }
}
