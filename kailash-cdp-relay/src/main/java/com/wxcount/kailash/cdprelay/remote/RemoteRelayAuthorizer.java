/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.AuthContext;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class RemoteRelayAuthorizer implements RelayAuthorizer {

  private final DataplaneClient client;

  public RemoteRelayAuthorizer(DataplaneClient client) {
    this.client = client;
  }

  @Override
  public SlotView authorize(String slotId) {
    RelayAuthorization authorization = client.authorize(slotId, RelayCredentials.get());

    AuthContext.set(
        new AuthContext.CurrentUser(
            authorization.userId(), authorization.username(), authorization.role(), null));
    if (log.isDebugEnabled()) {
      log.debug(
          "[cdp-relay] AuthContext populated after control plane authorization, slotId={}, userId={}, role={}",
          slotId,
          authorization.userId(),
          authorization.role());
    }
    return authorization.toSlotView();
  }
}
