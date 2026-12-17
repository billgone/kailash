/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SnapshotFacadeTest {

  private static final AuthContext.CurrentUser ROOT =
      new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);
  private static final AuthContext.CurrentUser ALICE =
      new AuthContext.CurrentUser("2", "alice", UserRole.USER, null);
  private static final AuthContext.CurrentUser BOB =
      new AuthContext.CurrentUser("3", "bob", UserRole.USER, null);

  private SlotService slotService;
  private SlotFacade slotFacade;
  private SnapshotFacade facade;

  @BeforeEach
  void setUp() {
    slotService = mock(SlotService.class);
    slotFacade = mock(SlotFacade.class);
    doAnswer(
            invocation -> {
              invocation.getArgument(2, Runnable.class).run();
              return null;
            })
        .when(slotFacade)
        .withInstanceReadLock(any(), any(), any(Runnable.class));

    AtomicReference<SnapshotFacade> self = new AtomicReference<>();
    facade =
        new SnapshotFacade(
            slotService,
            slotFacade,
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class),
            self::get);
    self.set(facade);
  }

  @Test
  void restoreRejectsAgentSnapshotForLocalSlot() {
    SlotEntity slot = slotOwnedBy("alice");
    slot.setInstanceName(null);
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", ALICE.userId());
    snap.setAgentId("agent-a");
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.agentIdOf(slot)).thenReturn(null);
    login(ALICE);

    assertThatThrownBy(() -> facade.restoreClaimInTransaction("snap-1"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("the control plane (LOCAL)")
        .hasMessageContaining("agent agent-a");
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static SlotEntity slotOwnedBy(String owner) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-x");
    slot.setOwner(owner);
    return slot;
  }

  private static SnapshotEntity snapshotOf(String snapshotId, String slotId) {
    return snapshotOf(snapshotId, slotId, null);
  }

  private static SnapshotEntity snapshotOf(String snapshotId, String slotId, String owner) {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(snapshotId);
    snap.setSlotId(slotId);
    snap.setOwner(owner);
    snap.setSnapshotRef("es-snap-1");
    snap.setCreatedAt(Instant.now());
    return snap;
  }

  private static void login(AuthContext.CurrentUser user) {
    AuthContext.set(user.userId(), user.username(), user.role());
  }

  @Test
  @DisplayName(
      "restore: by the owner -- three stages orchestrated in order (inside the claim: snapshot"
          + " lookup -> row lock -> authz -> state flip; driver IO; finalize)")
  void restore_ownerDelegatesInOrder() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", ALICE.userId());
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-x")).thenReturn(slot);
    login(ALICE);

    assertThatCode(() -> facade.restore("snap-1")).doesNotThrowAnyException();

    InOrder order = inOrder(slotService);
    order.verify(slotService).findSnapshotOrThrow("snap-1");
    order.verify(slotService).lockSlotOrThrow("slot-x");
    order.verify(slotService).claimRestoring(slot);
    order.verify(slotService).driverRestore(slot, "es-snap-1");
    order.verify(slotService).finalizeRestore(eq("slot-x"), eq("snap-1"), anyLong());
    order.verifyNoMoreInteractions();
    verify(slotFacade).withInstanceReadLock(any(), any(), any(Runnable.class));
  }

  @Test
  @DisplayName("restore: ROOT accessing another user's slot is admitted")
  void restore_rootPassesOwnershipCheck() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x");
    SlotEntity slot = slotOwnedBy(BOB.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-x")).thenReturn(slot);
    login(ROOT);

    assertThatCode(() -> facade.restore("snap-1")).doesNotThrowAnyException();
    verify(slotService).driverRestore(slot, "es-snap-1");
  }

  @Test
  @DisplayName(
      "restore: snapshot missing -> 404 (same anti-enumeration shape -- the ownership check yields the same 404); no lock/restore touched")
  void restore_snapshotNotFound_404Before403() {
    when(slotService.findSnapshotOrThrow("ghost"))
        .thenThrow(new NotFoundException(SlotErrorCode.SNAPSHOT_NOT_FOUND));
    login(ALICE);

    assertThatThrownBy(() -> facade.restore("ghost")).isInstanceOf(NotFoundException.class);

    verify(slotService, never()).lockSlotOrThrow( anyString());

    verify(slotService, never()).driverRestore( any(), any());

  }

  @Test
  @DisplayName("restore: slot missing at the row-lock stage -> 404 propagated, no restore touched")
  void restore_slotNotFoundAtLock_propagatesWithoutRestoring() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-gone", ALICE.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-gone"))
        .thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));
    login(ALICE);

    assertThatThrownBy(() -> facade.restore("snap-1")).isInstanceOf(NotFoundException.class);

    verify(slotService, never()).driverRestore( any(), any());

  }

  @Test
  @DisplayName(
      "restore: another user's access -> 404 (indistinguishable from missing, anti-enumeration); no lock/restore touched")
  void restore_otherUser_notFoundSameShape() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", BOB.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    login(ALICE);

    assertThatThrownBy(() -> facade.restore("snap-1"))
        .isInstanceOf(NotFoundException.class)

        .hasMessage("snapshot not found: snap-1");

    verify(slotService, never()).lockSlotOrThrow( anyString());

    verify(slotService, never()).driverRestore( any(), any());

  }

  @Test
  @DisplayName("restore: no auth context -> 401 fail-fast, no restore touched")
  void restore_unauthenticated_failsFast() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", ALICE.userId());
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-x")).thenReturn(slot);

    assertThatThrownBy(() -> facade.restore("snap-1")).isInstanceOf(UnauthorizedException.class);

    verify(slotService, never()).driverRestore( any(), any());

  }

  @Test
  @DisplayName(
      "restore: driver IO exception propagates as the same instance + the revert leg is invoked (the facade does not wrap)")
  void restore_downstreamException_propagatesAsIs() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", ALICE.userId());
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    IllegalStateException infraDown = new IllegalStateException("es-restore-failed");
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    when(slotService.lockSlotOrThrow("slot-x")).thenReturn(slot);
    doThrow(infraDown).when(slotService).driverRestore(slot, "es-snap-1");
    login(ALICE);

    assertThatThrownBy(() -> facade.restore("snap-1")).isSameAs(infraDown);

    verify(slotService).revertRestore(eq("slot-x"), eq("snap-1"), same(infraDown), anyLong());

    verify(slotService, never()).finalizeRestore( anyString(), anyString(), anyLong());

  }

  @Test
  @DisplayName(
      "deleteSnapshot: delegates exactly once with cascade=false + API triggerSource (the"
          + " SNAPSHOT_DELETE record is single-pointed in SlotService)")
  void deleteSnapshot_delegatesExactlyOnceWithExplicitDeleteParams() {
    SnapshotEntity snap = snapshotOf("snap-1", "slot-x", ALICE.userId());
    when(slotService.findSnapshotOrThrow("snap-1")).thenReturn(snap);
    login(ALICE);

    assertThatCode(() -> facade.deleteSnapshot("snap-1")).doesNotThrowAnyException();

    InOrder order = inOrder(slotService);
    order.verify(slotService).findSnapshotOrThrow("snap-1");
    order.verify(slotService).deleteSnapshot(snap, false, TriggerSource.API);
    order.verifyNoMoreInteractions();
  }
}
