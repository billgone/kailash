/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;

/**
 * The credential group is being created or released; callers may retry under SLOT_TRANSITIONAL, and
 * this acquire attempt does not require resource cleanup.
 */
public class CredentialGroupInProgressException extends ConflictException {

  private final long credentialGroupId;
  private final String slotId;

  public CredentialGroupInProgressException(long credentialGroupId, String slotId) {
    super(
        SlotErrorCode.SLOT_TRANSITIONAL,
        "credential group "
            + credentialGroupId
            + " is creating or releasing, slot "
            + slotId
            + "; retry later");
    this.credentialGroupId = credentialGroupId;
    this.slotId = slotId;
  }

  /**
   * Reconstruction entry point for the standalone agent channel: the wire carries only the error
   * code and original message, not group or slot IDs; both remain unknown and are never parsed from
   * the message.
   */
  public CredentialGroupInProgressException(ErrorCode errorCode, String message) {
    super(errorCode, message);
    this.credentialGroupId = -1;
    this.slotId = null;
  }

  public long getCredentialGroupId() {
    return credentialGroupId;
  }

  public String getSlotId() {
    return slotId;
  }
}
