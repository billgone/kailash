/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProbeFacadeTest {

  private static final AuthContext.CurrentUser ROOT =
      new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);
  private static final AuthContext.CurrentUser ALICE =
      new AuthContext.CurrentUser("2", "alice", UserRole.USER, null);
  private static final AuthContext.CurrentUser BOB =
      new AuthContext.CurrentUser("3", "bob", UserRole.USER, null);

  private SlotService slotService;
  private ProbeFacade facade;

  @BeforeEach
  void setUp() {
    slotService = mock(SlotService.class);
    facade = new ProbeFacade(slotService);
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

  private static void login(AuthContext.CurrentUser user) {
    AuthContext.set(user.userId(), user.username(), user.role());
  }

  @Test
  @DisplayName(
      "health: accessed by the owner -- orchestration in order (lookup -> authz -> probe), result passed through as-is")
  void health_ownerDelegatesInOrderAndReturnsProbe() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    ProbeResult.HealthProbe probe =
        new ProbeResult.HealthProbe("slot-x", SlotStatus.ALLOCATED, "green", Instant.now());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeHealth(slot)).thenReturn(probe);
    login(ALICE);

    ProbeResult.HealthProbe out = facade.health("slot-x");

    assertThat(out).isSameAs(probe);
    InOrder order = inOrder(slotService);
    order.verify(slotService).findSlotOrThrow("slot-x");
    order.verify(slotService).probeHealth(slot);
    order.verifyNoMoreInteractions();
  }

  @Test
  @DisplayName("health: ROOT accessing another user's slot is admitted")
  void health_rootPassesOwnershipCheck() {
    SlotEntity slot = slotOwnedBy(BOB.userId());
    ProbeResult.HealthProbe probe =
        new ProbeResult.HealthProbe("slot-x", SlotStatus.PROVISIONED, "yellow", Instant.now());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeHealth(slot)).thenReturn(probe);
    login(ROOT);

    assertThat(facade.health("slot-x")).isSameAs(probe);
    verify(slotService).probeHealth(slot);
  }

  @Test
  @DisplayName("health: slot missing -> 404 propagated, no probe touched")
  void health_slotNotFound_propagatesWithoutProbing() {
    when(slotService.findSlotOrThrow("ghost"))
        .thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));
    login(ALICE);

    assertThatThrownBy(() -> facade.health("ghost")).isInstanceOf(NotFoundException.class);

    verify(slotService, never()).probeHealth( any());

  }

  @Test
  @DisplayName("health: another user's access -> 403 (verbatim message), no probe touched")
  void health_otherUser_forbiddenWithoutProbing() {
    SlotEntity slot = slotOwnedBy(BOB.userId());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    login(ALICE);

    assertThatThrownBy(() -> facade.health("slot-x"))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("slot slot-x belongs to another user");

    verify(slotService, never()).probeHealth( any());

  }

  @Test
  @DisplayName("health: no auth context -> 401 fail-fast, no probe touched")
  void health_unauthenticated_failsFast() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);

    assertThatThrownBy(() -> facade.health("slot-x")).isInstanceOf(UnauthorizedException.class);

    verify(slotService, never()).probeHealth( any());

  }

  @Test
  @DisplayName("logs: paging/search params passed through one by one, result returned as-is")
  void logs_passesPagingAndQueryThrough() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    ProbeResult.LogsProbe probe = new ProbeResult.LogsProbe("slot-x", 1, 20, 0L, List.of());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeLogs(slot, 1, 20, "error")).thenReturn(probe);
    login(ALICE);

    ProbeResult.LogsProbe out = facade.logs("slot-x", 1, 20, "error");

    assertThat(out).isSameAs(probe);
    InOrder order = inOrder(slotService);
    order.verify(slotService).findSlotOrThrow("slot-x");
    order.verify(slotService).probeLogs(slot, 1, 20, "error");
    order.verifyNoMoreInteractions();
  }

  @Test
  @DisplayName("logs: slot missing -> 404 propagated, no probe touched")
  void logs_slotNotFound_propagatesWithoutProbing() {
    when(slotService.findSlotOrThrow("ghost"))
        .thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));
    login(ALICE);

    assertThatThrownBy(() -> facade.logs("ghost", 0, 50, null))
        .isInstanceOf(NotFoundException.class);

    verify(slotService, never()).probeLogs( any(), anyInt(), anyInt(), any());

  }

  @Test
  @DisplayName("stats: accessed by the owner -- result passed through as-is")
  void stats_ownerDelegatesAndReturnsProbe() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    ProbeResult.StatsProbe probe = new ProbeResult.StatsProbe("slot-x", 42L, "1.2kb", Map.of());
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeStats(slot)).thenReturn(probe);
    login(ALICE);

    assertThat(facade.stats("slot-x")).isSameAs(probe);
    InOrder order = inOrder(slotService);
    order.verify(slotService).findSlotOrThrow("slot-x");
    order.verify(slotService).probeStats(slot);
    order.verifyNoMoreInteractions();
  }

  @Test
  @DisplayName("stats: non-ROOT access to an ownerless slot -> 403, no probe touched")
  void stats_ownerlessSlot_nonRootForbidden() {
    SlotEntity slot = slotOwnedBy(null);
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    login(ALICE);

    assertThatThrownBy(() -> facade.stats("slot-x")).isInstanceOf(ForbiddenException.class);

    verify(slotService, never()).probeStats( any());

  }

  @Test
  @DisplayName("stats: downstream probe exception propagates as-is (the facade does not wrap)")
  void stats_downstreamException_propagatesAsIs() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    IllegalStateException infraDown = new IllegalStateException("es-down");
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeStats(slot)).thenThrow(infraDown);
    login(ALICE);

    assertThatThrownBy(() -> facade.stats("slot-x")).isSameAs(infraDown);
  }

  @Test
  @DisplayName(
      "logs: driver's design-unsupported UOE -> 501 PROBE_LOGS_UNSUPPORTED (category + cause in the message)")
  void logs_designUnsupported_translatedTo501() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    slot.setCategory("chrome");
    UnsupportedOperationException unsupported =
        new UnsupportedOperationException(
            "chrome slots do not support logs (browser contexts carry no log semantics)");
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeLogs(slot, 0, 50, null)).thenThrow(unsupported);
    login(ALICE);

    assertThatThrownBy(() -> facade.logs("slot-x", 0, 50, null))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("category chrome does not support logs")
        .hasMessageContaining("browser contexts carry no log semantics")
        .hasCause(unsupported);
  }

  @Test
  @DisplayName("logs: non-UOE downstream exception propagates as-is (only UOE is translated)")
  void logs_nonUoeDownstreamException_propagatesAsIs() {
    SlotEntity slot = slotOwnedBy(ALICE.userId());
    IllegalStateException esDown = new IllegalStateException("es-down");
    when(slotService.findSlotOrThrow("slot-x")).thenReturn(slot);
    when(slotService.probeLogs(slot, 0, 50, null)).thenThrow(esDown);
    login(ALICE);

    assertThatThrownBy(() -> facade.logs("slot-x", 0, 50, null)).isSameAs(esDown);
  }
}
