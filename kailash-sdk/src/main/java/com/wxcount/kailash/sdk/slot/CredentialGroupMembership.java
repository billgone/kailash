/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

/**
 * Membership operations used by drivers with shared credential groups.
 *
 * <p>The group id and slot id are independent identifiers. Implementations resolve the group by
 * {@code credentialGroupId}, resolve the member by {@code slotId}, and verify that the member's
 * group id matches. Compensation may call {@link #leave} after the slot row has been deleted.
 * Derived groups do not call these operations.
 */
public interface CredentialGroupMembership {

  /**
   * Joins a slot to its shared credential group.
   *
   * @param credentialGroupId group row identifier carried by the shell request
   * @param slotId member slot identifier
   * @param requestedPassword password proposed by this slot when it becomes the creator
   * @return the create, reuse, or in-progress decision and account data
   */
  CredentialGroupJoinResult join(long credentialGroupId, String slotId, String requestedPassword);

  /**
   * Confirms account creation and stores the actual password and optional group namespace.
   *
   * @param credentialGroupId group row identifier
   * @param slotId creator slot identifier
   * @param actualPassword password used to create the account
   * @param groupHex group namespace for categories that use one, or {@code null}
   */
  void confirm(long credentialGroupId, String slotId, String actualPassword, String groupHex);

  /**
   * Marks a slot as having left its shared credential group.
   *
   * @param credentialGroupId group row identifier, still available when the slot row was deleted
   * @param slotId departing slot identifier
   * @param accountCreated whether this operation knows the account was created on the instance
   * @return whether this was the last member and the remaining member resource names
   */
  CredentialGroupLeaveResult leave(long credentialGroupId, String slotId, boolean accountCreated);
}
