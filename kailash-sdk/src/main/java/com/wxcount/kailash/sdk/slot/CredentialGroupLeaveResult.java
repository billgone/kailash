/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.List;
import java.util.Objects;

/**
 * Result of leaving a shared credential group.
 *
 * @param last whether the departing slot was the last member that had not left yet
 * @param memberResourceNames immutable, non-null resource names of the other members that have not
 *     left; empty when none remain
 *     <p>Rejects null member names and takes an immutable defensive copy.
 */
public record CredentialGroupLeaveResult(boolean last, List<String> memberResourceNames) {

  public CredentialGroupLeaveResult {
    memberResourceNames =
        List.copyOf(
            Objects.requireNonNull(memberResourceNames, "memberResourceNames must not be null"));
  }
}
