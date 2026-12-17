/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.util.function.Function;
import org.springframework.beans.factory.ObjectProvider;

public final class RelaySeams {

  private final ObjectProvider<RelayAuthorizer> authorizerProvider;
  private final ObjectProvider<Function<String, CdpRelayHooks>> hooksResolverProvider;

  public RelaySeams(
      ObjectProvider<RelayAuthorizer> authorizerProvider,
      ObjectProvider<Function<String, CdpRelayHooks>> hooksResolverProvider) {
    this.authorizerProvider = authorizerProvider;
    this.hooksResolverProvider = hooksResolverProvider;
  }

  public RelayAuthorizer.SlotView authorize(String slotId) {
    return authorizer().authorize(slotId);
  }

  public RelayAuthorizer authorizer() {
    RelayAuthorizer authorizer = authorizerProvider.getIfAvailable();
    if (authorizer == null) {
      throw new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE);
    }
    return authorizer;
  }

  public Function<String, CdpRelayHooks> hooksResolver() {
    Function<String, CdpRelayHooks> resolver = hooksResolverProvider.getIfAvailable();
    if (resolver == null) {
      throw new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE);
    }
    return resolver;
  }
}
