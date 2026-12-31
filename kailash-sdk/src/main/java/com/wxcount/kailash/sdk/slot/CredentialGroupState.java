/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

/**
 * Shared credential group lifecycle state.
 *
 * <p>{@code PENDING} means the group row exists but its account has not been created yet; {@code
 * ACTIVE} means the account is ready; {@code RELEASING} means the last member is removing the
 * account and no new member may join.
 */
public enum CredentialGroupState {
  PENDING,
  ACTIVE,
  RELEASING
}
