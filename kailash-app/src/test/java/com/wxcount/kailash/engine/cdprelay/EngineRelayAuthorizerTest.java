/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.cdprelay;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class EngineRelayAuthorizerTest {

  private static final String SLOT_ID = "slot-relay-1";

  private final SlotFacade slotFacade = mock(SlotFacade.class);
  private final EngineRelayAuthorizer authorizer = new EngineRelayAuthorizer(slotFacade);

  @BeforeEach
  void setUp() {
    AuthContext.set("7", "user-7", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "seam implementation: EngineRelayAuthorizer implements RelayAuthorizer (the relay gate consumes the interface)")
  void implementsRelayAuthorizerSeam() {
    assertThat(authorizer).isInstanceOf(RelayAuthorizer.class);
  }

  @Test
  @DisplayName(
      "delegation: authorize calls relayCheckConnect first (the subject taken from the current"
          + " AuthContext value), feeds the admitted entity straight into relaySlotView, and hands"
          + " the view out as-is (the same instance)")
  void authorizeChecksConnectThenViews() {
    SlotView expected =
        new SlotView(
            SLOT_ID,
            "chrome",
            "CTX-ABC",
            "chrome-1",
            "http://chrome-1:9222",
            Instant.now().plusSeconds(600));
    SlotEntity checked = new SlotEntity();
    checked.setSlotId(SLOT_ID);
    when(slotFacade.relayCheckConnect(
            eq(SLOT_ID), eq(new AuthContext.CurrentUser("7", "user-7", UserRole.USER, null))))
        .thenReturn(checked);
    when(slotFacade.relaySlotView(checked)).thenReturn(expected);

    SlotView out = authorizer.authorize(SLOT_ID);

    assertThat(out).isSameAs(expected);
    verify(slotFacade)
        .relayCheckConnect(
            SLOT_ID, new AuthContext.CurrentUser("7", "user-7", UserRole.USER, null));
    verify(slotFacade).relaySlotView(checked);
    verifyNoMoreInteractions(slotFacade);
  }

  @Test
  @DisplayName(
      "short-circuit: a rejected decision (ForbiddenException) propagates as-is and no view read is"
          + " issued (decide before view -- rejection short-circuits)")
  void facadeExceptionPropagatesAsIsWithoutViewRead() {
    ForbiddenException forbidden = new ForbiddenException(AuthErrorCode.FORBIDDEN, "slot rejected");
    doThrow(forbidden)
        .when(slotFacade)
        .relayCheckConnect(
            SLOT_ID, new AuthContext.CurrentUser("7", "user-7", UserRole.USER, null));

    assertThatThrownBy(() -> authorizer.authorize(SLOT_ID)).isSameAs(forbidden);

    verify(slotFacade)
        .relayCheckConnect(
            SLOT_ID, new AuthContext.CurrentUser("7", "user-7", UserRole.USER, null));

    verify(slotFacade, never()).relaySlotView( any( SlotEntity.class));

    verifyNoMoreInteractions(slotFacade);
  }
}
