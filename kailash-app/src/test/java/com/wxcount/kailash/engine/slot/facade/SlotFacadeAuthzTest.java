/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotFacadeAuthzTest {

  private static final AuthContext.CurrentUser ROOT =
      new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);
  private static final AuthContext.CurrentUser ALICE =
      new AuthContext.CurrentUser("2", "alice", UserRole.USER, null);
  private static final AuthContext.CurrentUser BOB =
      new AuthContext.CurrentUser("3", "bob", UserRole.USER, null);

  private static SlotEntity slotOwnedBy(String owner) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-x");
    slot.setOwner(owner);
    return slot;
  }

  @Test
  @DisplayName(
      "requireRoot: USER 403 (both the plain and the annotated versions have messages verbatim-aligned with the old implementation)")
  void requireRootRejectsUser() {
    assertThatThrownBy(() -> Authz.requireRoot(ALICE)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> Authz.requireRoot(BOB, "category enable/disable"))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("category enable/disable requires ROOT");
    assertThatCode(() -> Authz.requireRoot(ROOT)).doesNotThrowAnyException();
    assertThatCode(() -> Authz.requireRoot(ROOT, "instance registration"))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "checkSlotOwner: owner self/ROOT admitted; an ownerless slot only for ROOT; others get a 403 with a verbatim-aligned message")
  void checkSlotOwnerMatrix() {
    assertThatCode(() -> Authz.checkSlotOwner(slotOwnedBy("2"), ALICE)).doesNotThrowAnyException();
    assertThatCode(() -> Authz.checkSlotOwner(slotOwnedBy("3"), ROOT)).doesNotThrowAnyException();
    assertThatCode(() -> Authz.checkSlotOwner(slotOwnedBy(null), ROOT)).doesNotThrowAnyException();
    assertThatThrownBy(() -> Authz.checkSlotOwner(slotOwnedBy(null), ALICE))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> Authz.checkSlotOwner(slotOwnedBy("3"), ALICE))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("slot slot-x belongs to another user");
  }
}
