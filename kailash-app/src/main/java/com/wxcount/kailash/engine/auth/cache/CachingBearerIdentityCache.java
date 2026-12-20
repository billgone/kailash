/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.github.benmanes.caffeine.cache.Ticker;
import com.wxcount.common.cache.TypedCache;
import com.wxcount.framework.cache.TypedCacheBuilder;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.function.Function;

public final class CachingBearerIdentityCache implements BearerIdentityCache {

  private static final String METRIC_PREFIX = "kailash.auth.bearer_cache";

  private final TypedCache<BearerIdentityKey, BearerIdentity> cache;

  private final AfterCommitInvalidation afterCommit;

  public CachingBearerIdentityCache(
      TypedCache<BearerIdentityKey, BearerIdentity> cache, AfterCommitInvalidation afterCommit) {
    this.cache = cache;
    this.afterCommit = afterCommit;
  }

  public static TypedCache<BearerIdentityKey, BearerIdentity> newTypedCache(
      long maximumSize, MeterRegistry registry) {
    return TypedCacheBuilder.<BearerIdentityKey, BearerIdentity>create()
        .maximumSize(maximumSize)
        .clock(Clock.systemUTC())
        .ticker(Ticker.systemTicker())
        .metrics(METRIC_PREFIX, registry, InvalidationReason.class)
        .build();
  }

  @Override
  public BearerIdentityLookupResult get(
      BearerIdentityKey key, Function<BearerIdentityKey, BearerIdentity> loader) {
    boolean[] loaded = {false};
    BearerIdentity identity =
        cache.get(
            key,
            k -> {
              loaded[0] = true;
              return loader.apply(k);
            });
    return new BearerIdentityLookupResult(identity, !loaded[0] && identity != null);
  }

  @Override
  public void invalidateTokenAfterCommit(BearerIdentityKey key, InvalidationReason reason) {
    afterCommit.registerTokenInvalidation(key, reason);
  }

  @Override
  public void invalidateUserAfterCommit(String userId, InvalidationReason reason) {
    afterCommit.registerUserInvalidation(userId, reason);
  }
}
