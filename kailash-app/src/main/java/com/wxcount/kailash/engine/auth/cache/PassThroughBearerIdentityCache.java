/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import java.util.function.Function;

public final class PassThroughBearerIdentityCache implements BearerIdentityCache {

  @Override
  public BearerIdentityLookupResult get(
      BearerIdentityKey key, Function<BearerIdentityKey, BearerIdentity> loader) {
    return new BearerIdentityLookupResult(loader.apply(key), false);
  }

  @Override
  public void invalidateTokenAfterCommit(BearerIdentityKey key, InvalidationReason reason) {

  }

  @Override
  public void invalidateUserAfterCommit(String userId, InvalidationReason reason) {

  }
}
