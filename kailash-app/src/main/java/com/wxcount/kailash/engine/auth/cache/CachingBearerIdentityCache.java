/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.github.benmanes.caffeine.cache.Ticker;
import com.wxcount.common.cache.TypedCache;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.framework.cache.TypedCacheBuilder;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.function.Function;

public final class CachingBearerIdentityCache implements BearerIdentityCache {

  private static final String METRIC_PREFIX = "kailash.auth.bearer_cache";

  private final TypedCache<BearerIdentityKey, BearerIdentity> cache;

  public CachingBearerIdentityCache(TypedCache<BearerIdentityKey, BearerIdentity> cache) {
    this.cache = cache;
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
    boolean hit = cache.containsKey(key);
    BearerIdentity identity = cache.get(key, loader);
    return BearerIdentityLookupResult.of(identity, hit && identity != null);
  }

  @Override
  public void invalidateTokenAfterCommit(BearerIdentityKey key, InvalidationReason reason) {
    throw unsupportedSynchronousInvalidation();
  }

  @Override
  public void invalidateUserAfterCommit(String userId, InvalidationReason reason) {
    throw unsupportedSynchronousInvalidation();
  }

  private static InternalErrorException unsupportedSynchronousInvalidation() {
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "Bearer 身份缓存条目必须在事务提交后失效（提交前清条目会被并发加载写回旧值）；" + "本实例未配置提交后失效登记，不能执行失效");
  }
}
