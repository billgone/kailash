/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

/**
 * Authentication/authorization error codes (prefix AUTH, number range 1xxx).
 *
 * <p>The enum static block self-registers into {@link ErrorCodeRegistry} (same pattern as {@link
 * SlotErrorCode}). The messageKey maps to an i18n resource key (the {@code i18n/kailash-messages}
 * basename carries the translations).
 */
public enum AuthErrorCode implements StandardErrorCode {

  /** Not authenticated (401, missing Authorization header or unrecognized format). */
  UNAUTHENTICATED("AUTH", 1001, "kailash.auth.unauthenticated", 401),

  /**
   * Bad credentials (401, Basic user does not exist or password mismatch — identical wording for
   * anti-enumeration).
   */
  BAD_CREDENTIALS("AUTH", 1002, "kailash.auth.bad_credentials", 401),

  /** The token has expired or has been revoked (401). */
  TOKEN_EXPIRED("AUTH", 1003, "kailash.auth.token_expired", 401),

  /**
   * Authenticated but not authorized (403, a normal user touching another user's slot / calling a
   * root-only endpoint).
   */
  FORBIDDEN("AUTH", 1004, "kailash.auth.forbidden", 403),

  /** The user does not exist (404). */
  USER_NOT_FOUND("AUTH", 1005, "kailash.auth.user_not_found", 404),

  /** The username already exists (409). */
  USERNAME_TAKEN("AUTH", 1006, "kailash.auth.username_taken", 409),

  /** The user still has active slots; deletion is not allowed (409). */
  USER_HAS_ACTIVE_SLOTS("AUTH", 1007, "kailash.auth.user_has_active_slots", 409),

  /**
   * The old password does not match (400, old-password verification failed when a normal user
   * changes their own password).
   */
  INVALID_OLD_PASSWORD("AUTH", 1009, "kailash.auth.invalid_old_password", 400),

  /**
   * The nickname already exists (409, increment from 2026-09-02 Task 6b
   * (kailash/docs/superpowers/plans/2026-09-02-kailash-simple-auth.md) — nick_name is globally
   * unique).
   */
  NICKNAME_TAKEN("AUTH", 1010, "kailash.auth.nickname_taken", 409),

  /**
   * The endpoint is disabled in external authentication mode (501, wxcount-iam M3-P2 Task 2
   * (docs/superpowers/plans/2026-09-21-wxcount-iam-m3p2-external-mode.md)) — user management
   * belongs to wxcount-iam (the local account system is turned off: login token exchange, the four
   * user write endpoints, and the three /me endpoints). The message text carries a "go to
   * wxcount-iam" pointer via i18n.
   *
   * <p>Number 1011: the M3-P2 plan
   * (docs/superpowers/plans/2026-09-21-wxcount-iam-m3p2-external-mode.md) originally wrote
   * AUTH-1010, but 1010 was already taken by {@link #NICKNAME_TAKEN} (2026-09-02, earlier than the
   * plan) — a number collision in {@code ErrorCodeRegistry} raises an {@code AssertionError}, so
   * the next free number was taken (1008 is an intentional gap left by the design and is not
   * backfilled).
   */
  MODE_EXTERNAL("AUTH", 1011, "kailash.auth.mode_external", 501),

  /**
   * The user still has snapshots; deletion is not allowed (409, 2026-10-12 security ledger i4 —
   * orphan-snapshot guard).
   *
   * <p>Snapshots are not cascade-deleted along with the user: after a user is deleted, the
   * snapshots they owned point to a deleted user and become orphans — visibility is strictly
   * private (anyone who is neither the owner nor ROOT gets the same 404 as "not found"), invisible
   * and non-cleanable for normal users, with only ROOT as the fallback; moreover {@code
   * SnapshotQuotaGuard} re-checks the quota against the owner row, and the check is skipped when
   * the owner row is missing — orphan snapshots occupy disk without counting against quota. The
   * delete-user precondition therefore checks snapshots in addition to active slots: any user with
   * snapshots gets a 409 — clear the snapshots first, then delete the user. Number 1012: follows
   * {@link #MODE_EXTERNAL} (1011 — 1008 is an intentional gap left by the design).
   */
  USER_HAS_SNAPSHOTS("AUTH", 1012, "kailash.auth.user_has_snapshots", 409);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  AuthErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
    this.modulePrefix = modulePrefix;
    this.sequence = sequence;
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  @Override
  public String modulePrefix() {
    return modulePrefix;
  }

  @Override
  public int sequence() {
    return sequence;
  }

  @Override
  public String messageKey() {
    return messageKey;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }

  static {
    for (AuthErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
