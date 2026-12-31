/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.List;
import java.util.Objects;

/**
 * Result of joining a shared credential group.
 *
 * @param decision whether this slot creates, reuses, or waits for the group account
 * @param username the group account name
 * @param password the requested password for {@code CREATE}, the stored password for {@code REUSE},
 *     or {@code null} for {@code IN_PROGRESS}
 * @param groupHex the persisted group namespace for ES/MinIO reuse, or {@code null} when absent
 * @param memberResourceNames immutable, non-null resource names of current members; empty for
 *     {@code CREATE} and {@code IN_PROGRESS}, and for reuse without members
 *     <p>Rejects null member names and takes an immutable defensive copy.
 */
public record CredentialGroupJoinResult(
    CredentialGroupJoinDecision decision,
    String username,
    String password,
    String groupHex,
    List<String> memberResourceNames) {

  public CredentialGroupJoinResult {
    memberResourceNames =
        List.copyOf(
            Objects.requireNonNull(memberResourceNames, "memberResourceNames must not be null"));
  }
}
