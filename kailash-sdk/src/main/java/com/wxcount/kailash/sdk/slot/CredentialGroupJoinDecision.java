/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

/**
 * Driver-facing decision after joining a shared credential group.
 *
 * <p>{@code CREATE} makes this slot responsible for creating the account and then confirming it;
 * {@code REUSE} uses the existing account; {@code IN_PROGRESS} performs no DDL and is retried as a
 * conflict by the caller.
 */
public enum CredentialGroupJoinDecision {
  CREATE,
  REUSE,
  IN_PROGRESS
}
