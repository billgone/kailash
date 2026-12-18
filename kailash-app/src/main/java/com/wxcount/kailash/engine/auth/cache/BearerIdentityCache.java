/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import java.util.function.Function;

public interface BearerIdentityCache {

  BearerIdentityLookupResult get(
      BearerIdentityKey key, Function<BearerIdentityKey, BearerIdentity> loader);

  void invalidateTokenAfterCommit(BearerIdentityKey key, InvalidationReason reason);

  void invalidateUserAfterCommit(String userId, InvalidationReason reason);
}
