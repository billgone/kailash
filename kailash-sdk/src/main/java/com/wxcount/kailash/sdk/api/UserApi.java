/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UserResponse;
import java.util.List;

/**
 * User management contract (the /api/users four operations + self endpoints) — responses are always
 * {@link UserResponse} (passwordHash never leaves the API surface).
 *
 * <p><b>External authentication mode gate</b>: when {@code kailash.auth.mode=external}, the write
 * surface of the local account system (create / delete / changePassword / changeOwnPassword /
 * updateOwnProfile) returns 501 {@code MODE_EXTERNAL} (user management belongs to wxcount-iam).
 * {@code list} and {@code getCurrentUser} are not gated: they read the wxcount-iam user directory,
 * including the role calculated by the same mapping used for token authentication.
 */
public interface UserApi {

  /**
   * Creates a user (ROOT-only).
   *
   * @param username username (unique across the store; blank → DTO bean validation 400)
   * @param nickName nickname (unique across the store; blank → DTO bean validation 400)
   * @param password plaintext password (at least 8 characters and not in the top-100 weak-password
   *     list — rejected by DTO bean validation; persisted as BCrypt)
   * @param role role (ROOT administrator / USER regular user / AGENT data-plane service account)
   * @param tenantId owning tenant (channel 1 of multitenant and placement design §2.2; optional —
   *     USER defaults to the default tenant, AGENT may only carry TENANT pool, ROOT must not carry
   *     one; referencing an unregistered tenant → 400)
   * @param agentPool pool membership of the AGENT account (optional; {@code TENANT|PROVIDER},
   *     case-insensitive — only AGENT may carry it and must carry it; any other role → 400)
   * @return the created user (without passwordHash)
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.BadRequestException invalid role/tenantId/agentPool
   *     combination (INVALID_ARGUMENT, 400 — see parameter descriptions)
   * @throws com.wxcount.common.exception.ConflictException username or nickname already taken
   *     (USERNAME_TAKEN / NICKNAME_TAKEN, 409)
   * @throws com.wxcount.common.exception.SystemException external authentication mode
   *     (MODE_EXTERNAL, 501)
   */
  UserResponse create(
      String username,
      String nickName,
      String password,
      UserRole role,
      String tenantId,
      String agentPool);

  /**
   * Lists all users (ROOT-only). In local mode it reads the local ka_user table; in external mode
   * it reads the wxcount-iam user directory (remote users have a null {@code createdAt} — the
   * directory endpoint has no such field).
   *
   * @return all users (without passwordHash)
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.ServiceUnavailableException in external mode, the
   *     wxcount-iam user directory is unavailable (503)
   */
  List<UserResponse> list();

  /**
   * Deletes a user (ROOT-only): active-slot precondition check → revoke all tokens → delete the
   * row, in a single transaction.
   *
   * @param userId user id (21-character nanoID string)
   * @throws com.wxcount.common.exception.NotFoundException user does not exist (USER_NOT_FOUND,
   *     404)
   * @throws com.wxcount.common.exception.ConflictException the user has active slots
   *     (USER_HAS_ACTIVE_SLOTS, 409)
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.SystemException external authentication mode
   *     (MODE_EXTERNAL, 501)
   */
  void delete(String userId);

  /**
   * ROOT changes any user's password (no old-password verification — this is the forgotten-password
   * unlock path); changing the password kicks all sessions offline.
   *
   * @param userId user id (21-character nanoID string)
   * @param newPassword new plaintext password (at least 8 characters and not in the top-100
   *     weak-password list — rejected by DTO bean validation)
   * @throws com.wxcount.common.exception.NotFoundException user does not exist (USER_NOT_FOUND,
   *     404)
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.SystemException external authentication mode
   *     (MODE_EXTERNAL, 501)
   */
  void changePassword(String userId, String newPassword);

  /**
   * Self-service password change (verifies the old password; any authenticated user including ROOT
   * changing their own); changing the password kicks sessions offline.
   *
   * @param oldPassword old plaintext password (for verification; blank → DTO bean validation 400)
   * @param newPassword new plaintext password (at least 8 characters and not in the top-100
   *     weak-password list — rejected by DTO bean validation)
   * @throws com.wxcount.common.exception.BadRequestException old password mismatch
   *     (INVALID_OLD_PASSWORD, 400)
   * @throws com.wxcount.common.exception.NotFoundException user does not exist (USER_NOT_FOUND,
   *     404; extremely rare — the account was deleted concurrently while the token was still valid)
   * @throws com.wxcount.common.exception.SystemException external authentication mode
   *     (MODE_EXTERNAL, 501)
   */
  void changeOwnPassword(String oldPassword, String newPassword);

  /**
   * Reads the caller's own profile (USER or ROOT; AGENT is rejected by the management-UI scope
   * filter).
   *
   * @param userId the caller's own user id (the HTTP entry resolves it from AuthContext in the
   *     controller)
   * @return the caller's own profile (without passwordHash); in external mode this is the matching
   *     wxcount-iam directory entry, with {@code createdAt/tenantId/agentPool} set to null
   * @throws com.wxcount.common.exception.NotFoundException user does not exist (USER_NOT_FOUND,
   *     404; extremely rare — the account was deleted concurrently while the token was still valid)
   * @throws com.wxcount.common.exception.ServiceUnavailableException in external mode, the
   *     wxcount-iam user directory is unavailable (503)
   */
  UserResponse getCurrentUser(String userId);

  /**
   * Self-service profile update (any authenticated user may only change themselves; sessions are
   * not kicked — tokens are bound to userId, so changing username does not affect existing
   * sessions). username / nickName are both optional (null/whitespace-only counts as not provided;
   * the trimmed value is persisted); at least one field must be provided; the role cannot be
   * self-changed.
   *
   * @param userId the caller's own user id (the HTTP entry resolves it from AuthContext in the
   *     controller)
   * @param username new username (optional, unique across the store)
   * @param nickName new nickname (optional, unique across the store)
   * @return the updated own profile (without passwordHash)
   * @throws com.wxcount.common.exception.BadRequestException neither field provided
   *     (INVALID_ARGUMENT, 400)
   * @throws com.wxcount.common.exception.NotFoundException user does not exist (USER_NOT_FOUND,
   *     404; extremely rare — the account was deleted concurrently while the token was still valid)
   * @throws com.wxcount.common.exception.ConflictException the new username or nickname is already
   *     taken by someone else (USERNAME_TAKEN / NICKNAME_TAKEN, 409; keeping the same value as
   *     one's own current value is not treated as a conflict)
   * @throws com.wxcount.common.exception.SystemException external authentication mode
   *     (MODE_EXTERNAL, 501)
   */
  UserResponse updateOwnProfile(String userId, String username, String nickName);
}
