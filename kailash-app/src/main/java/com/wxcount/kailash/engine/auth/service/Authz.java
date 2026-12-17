/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;

public final class Authz {

  private Authz() {}

  public static void requireRoot(AuthContext.CurrentUser current) {
    if (current.role() != UserRole.ROOT) {
      throw new ForbiddenException(AuthErrorCode.FORBIDDEN);
    }
  }

  public static void requireRoot(AuthContext.CurrentUser current, String action) {
    if (current.role() != UserRole.ROOT) {
      throw new ForbiddenException(AuthErrorCode.FORBIDDEN, action + " requires ROOT");
    }
  }

  public static void requireAgentOrRoot(AuthContext.CurrentUser current, String action) {
    if (current.role() != UserRole.AGENT && current.role() != UserRole.ROOT) {
      throw new ForbiddenException(AuthErrorCode.FORBIDDEN, action + " requires AGENT or ROOT");
    }
  }

  public static String tenantOf(AuthContext.CurrentUser current) {
    return current.role() == UserRole.ROOT ? null : current.tenantId();
  }

  public static void checkSlotOwner(SlotEntity slot, AuthContext.CurrentUser current) {
    if (current.role() == UserRole.ROOT || current.userId().equals(slot.getOwner())) {
      return;
    }
    throw new ForbiddenException(
        AuthErrorCode.FORBIDDEN, "slot " + slot.getSlotId() + " belongs to another user");
  }

  public static void checkSnapshotOwner(SnapshotEntity snapshot, AuthContext.CurrentUser current) {
    if (current.role() == UserRole.ROOT
        || (snapshot.getOwner() != null && current.userId().equals(snapshot.getOwner()))) {
      return;
    }

    throw new NotFoundException(
        SlotErrorCode.SNAPSHOT_NOT_FOUND, "snapshot not found: " + snapshot.getSnapshotId());
  }
}
