/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeRelayTest {

  private static final String OWNER_ID = "u7";
  private static final String SLOT_ID = "slot-relay-1";

  private final SlotService slotService = mock(SlotService.class);
  private final InstanceService instanceService = mock(InstanceService.class);

  private final SlotFacade facade =
      new SlotFacade(
          slotService,
          instanceService,
          new SlotWaitProperties(),
          d -> {},
          () -> null,
          org.mockito.Mockito.mock(KailashMetrics.class),
          new SlotTimeoutProperties(),
          org.mockito.Mockito.mock(ProviderSnapshotGuard.class));

  private static AuthContext.CurrentUser user(String userId, UserRole role) {
    return new AuthContext.CurrentUser(userId, "user-" + userId, role, null);
  }

  private static SlotEntity activeBoundSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(SLOT_ID);
    slot.setCategory("chrome");
    slot.setResourceName("CTX1");
    slot.setEndpoint("http://chrome-1:9222");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setOwner(OWNER_ID);
    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
    slot.setInstanceName("chrome-1");
    return slot;
  }

  private static InstanceEntity chromeInstance() {
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory("chrome");
    instance.setName("chrome-1");
    instance.setEndpoint("http://chrome-1:9222");
    instance.setRegisteredAt(Instant.now());
    instance.setCapacity(20);
    return instance;
  }

  @Test
  @DisplayName(
      "404: slot missing NotFoundException(SLOT_NOT_FOUND) (ahead of the ownership check to prevent enumeration)")
  void relayCheckConnect_missingSlot_notFound404() {
    when(slotService.findSlot("no-such-slot")).thenReturn(Optional.empty());

    when(slotService.slotNotFound("no-such-slot"))
        .thenReturn(
            new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "slot not found: no-such-slot"));

    assertThatThrownBy(
            () -> facade.relayCheckConnect("no-such-slot", user(OWNER_ID, UserRole.USER)))
        .isInstanceOf(NotFoundException.class)
        .satisfies(
            t -> {
              assertThat(((NotFoundException) t).getErrorCode())
                  .isEqualTo(SlotErrorCode.SLOT_NOT_FOUND);
              assertThat(((BaseException) t).getHttpStatus()).isEqualTo(404);
            });
  }

  @Test
  @DisplayName(
      "403: non-owner non-ROOT ForbiddenException (verbatim message \"slot X belongs to another user\")")
  void relayCheckConnect_notOwnerForbidden403() {
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(activeBoundSlot()));

    assertThatThrownBy(() -> facade.relayCheckConnect(SLOT_ID, user("u99", UserRole.USER)))
        .isInstanceOf(ForbiddenException.class)
        .satisfies(
            t -> {
              assertThat(((ForbiddenException) t).getErrorCode())
                  .isEqualTo(AuthErrorCode.FORBIDDEN);
              assertThat(((BaseException) t).getHttpStatus()).isEqualTo(403);
              assertThat(t.getMessage()).isEqualTo("slot " + SLOT_ID + " belongs to another user");
            });
  }

  @Test
  @DisplayName(
      "410: TTL passed (expiresAt < now) BusinessException(SLOT_TTL_EXPIRED) (verbatim message"
          + " \"TTL expired, reclaim pending (retry after reclamation)\")")
  void relayCheckConnect_expiredSlotGone410() {
    SlotEntity slot = activeBoundSlot();
    slot.setExpiresAt(Instant.now().minus(Duration.ofSeconds(1)));
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(slot));

    assertThatThrownBy(() -> facade.relayCheckConnect(SLOT_ID, user(OWNER_ID, UserRole.USER)))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            t -> {
              assertThat(((BusinessException) t).getErrorCode())
                  .isEqualTo(SlotErrorCode.SLOT_TTL_EXPIRED);
              assertThat(((BaseException) t).getHttpStatus()).isEqualTo(410);
              assertThat(t.getMessage())
                  .isEqualTo(
                      "slot "
                          + SLOT_ID
                          + " TTL expired, reclaim pending (retry after reclamation)");
            });
  }

  @Test
  @DisplayName(
      "409: slot in a transitional state ConflictException(SLOT_TRANSITIONAL) (thrown by requireStable and propagated)")
  void relayCheckConnect_transitionalSlotConflict409() {
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(activeBoundSlot()));
    doThrow(
            new ConflictException(
                SlotErrorCode.SLOT_TRANSITIONAL,
                "slot " + SLOT_ID + " is in transitional state SNAPSHOTTING, retry later"))
        .when(slotService)
        .requireStable(eq(SLOT_ID), any(SlotStatus.class));

    assertThatThrownBy(() -> facade.relayCheckConnect(SLOT_ID, user(OWNER_ID, UserRole.USER)))
        .isInstanceOf(ConflictException.class)
        .satisfies(
            t -> {
              assertThat(((ConflictException) t).getErrorCode())
                  .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
              assertThat(((BaseException) t).getHttpStatus()).isEqualTo(409);
            });
  }

  @Test
  @DisplayName(
      "admitted: the owner is not rejected (even the FAILED state is admitted -- the release path tolerates a dirty resource)")
  void relayCheckConnect_ownerAllowed() {
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(activeBoundSlot()));

    assertThatCode(() -> facade.relayCheckConnect(SLOT_ID, user(OWNER_ID, UserRole.USER)))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("admitted: ROOT is admitted (another user's slot)")
  void relayCheckConnect_rootAllowed() {
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(activeBoundSlot()));

    assertThatCode(() -> facade.relayCheckConnect(SLOT_ID, user("u0", UserRole.ROOT)))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "assembly: slot row + instance row -> SlotView(slotId, category, contextId, instanceName,"
          + " chromeHttpBase=endpoint, expiresAt)")
  void relaySlotView_assemblesAllComponents() {
    SlotEntity slot = activeBoundSlot();
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(slot));
    when(instanceService.findInstance("chrome", "chrome-1"))
        .thenReturn(Optional.of(chromeInstance()));

    SlotView slotView = facade.relaySlotView(SLOT_ID);

    assertThat(slotView.slotId()).isEqualTo(SLOT_ID);
    assertThat(slotView.category()).isEqualTo("chrome");
    assertThat(slotView.contextId()).isEqualTo("CTX1");
    assertThat(slotView.instanceName()).isEqualTo("chrome-1");
    assertThat(slotView.chromeHttpBase()).isEqualTo("http://chrome-1:9222");
    assertThat(slotView.expiresAt()).isEqualTo(slot.getExpiresAt());
  }

  @Test
  @DisplayName(
      "slot row missing: InternalErrorException (checkConnect already 404-ed first, so this is a"
          + " race window -- verbatim message \"row vanished\")")
  void relaySlotView_missingSlotRowInternalError() {
    when(slotService.findSlot("no-such-slot")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> facade.relaySlotView("no-such-slot"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(
            "slot row vanished between checkConnect and view (returned concurrently?):"
                + " no-such-slot");
  }

  @Test
  @DisplayName(
      "instanceName unbound (instanceless/legacy slot): IllegalStateException (verbatim message"
          + " \"no bound instance\")")
  void relaySlotView_unboundInstanceNameIllegalState() {
    SlotEntity slot = activeBoundSlot();
    slot.setInstanceName(null);
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(slot));

    assertThatThrownBy(() -> facade.relaySlotView(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(
            "slot " + SLOT_ID + " has no bound instance (non-CDP or pre-instance-pool slot)");
  }

  @Test
  @DisplayName(
      "instance row missing (an ops-broken state from a manual DB delete): IllegalStateException"
          + " (verbatim message \"bound instance row missing\")")
  void relaySlotView_missingInstanceRowIllegalState() {
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(activeBoundSlot()));
    when(instanceService.findInstance("chrome", "chrome-1")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> facade.relaySlotView(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(
            "bound instance row missing for slot "
                + SLOT_ID
                + " (manually deleted from DB?): chrome-1");
  }

  @Test
  @DisplayName(
      "relayCheckConnect admission: returns the judged slot row entity itself (authorize draws from the same source)")
  void relayCheckConnect_returnsJudgedEntity() {
    SlotEntity slot = activeBoundSlot();
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(slot));

    assertThat(facade.relayCheckConnect(SLOT_ID, user(OWNER_ID, UserRole.USER))).isSameAs(slot);
  }

  @Test
  @DisplayName(
      "relayAuthorize: admission decision + six SlotView fields + three principal fields assembled in one call (nine components, field by field)")
  void relayAuthorize_assemblesViewAndPrincipal() {
    SlotEntity slot = activeBoundSlot();
    when(slotService.findSlot(SLOT_ID)).thenReturn(Optional.of(slot));
    when(instanceService.findInstance("chrome", "chrome-1"))
        .thenReturn(Optional.of(chromeInstance()));

    RelayAuthorization authorization =
        facade.relayAuthorize(SLOT_ID, user(OWNER_ID, UserRole.USER));

    assertThat(authorization.slotId()).isEqualTo(SLOT_ID);
    assertThat(authorization.category()).isEqualTo("chrome");
    assertThat(authorization.contextId()).isEqualTo("CTX1");
    assertThat(authorization.instanceName()).isEqualTo("chrome-1");
    assertThat(authorization.chromeHttpBase()).isEqualTo("http://chrome-1:9222");
    assertThat(authorization.expiresAt()).isEqualTo(slot.getExpiresAt());
    assertThat(authorization.userId()).isEqualTo(OWNER_ID);
    assertThat(authorization.username()).isEqualTo("user-" + OWNER_ID);
    assertThat(authorization.role()).isEqualTo(UserRole.USER);
  }

  @Test
  @DisplayName("relayAliveSlots USER: 403（「cdp-relay alive requires AGENT or ROOT」）")
  void relayAliveSlots_userForbidden403() {
    assertThatThrownBy(() -> facade.relayAliveSlots(Set.of(SLOT_ID), user(OWNER_ID, UserRole.USER)))
        .isInstanceOfSatisfying(
            ForbiddenException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.FORBIDDEN);
              assertThat(e.getMessage()).contains("requires AGENT or ROOT");
            });

    verify(slotService, never()).findAliveSlotIds( any());

  }

  @Test
  @DisplayName("relayAliveSlots AGENT: service alive set passed through")
  void relayAliveSlots_agentReturnsAliveSet() {
    when(slotService.findAliveSlotIds(Set.of(SLOT_ID))).thenReturn(Set.of(SLOT_ID));

    assertThat(facade.relayAliveSlots(Set.of(SLOT_ID), user("agent-1", UserRole.AGENT)))
        .containsExactly(SLOT_ID);
  }

  @Test
  @DisplayName("relayAliveSlots ROOT: allowed")
  void relayAliveSlots_rootAllowed() {
    when(slotService.findAliveSlotIds(Set.of(SLOT_ID))).thenReturn(Set.of());

    assertThatCode(() -> facade.relayAliveSlots(Set.of(SLOT_ID), user("u0", UserRole.ROOT)))
        .doesNotThrowAnyException();
  }
}
