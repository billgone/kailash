/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.kailash.sdk.auth.UserRole;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CachingBearerIdentityCacheTest {

  private static final String METRIC_PREFIX = "kailash.auth.bearer_cache.";

  private static final BearerIdentityKey KEY = new BearerIdentityKey("a".repeat(64));

  private SimpleMeterRegistry registry;

  private TypedCache<BearerIdentityKey, BearerIdentity> typedCache;

  private CachingBearerIdentityCache cache;

  @BeforeEach
  void setUp() {
    registry = new SimpleMeterRegistry();
    typedCache = CachingBearerIdentityCache.newTypedCache(100, registry);
    cache = new CachingBearerIdentityCache(typedCache, new AfterCommitInvalidation(typedCache));
  }

  @Test
  void get_firstCallLoadsSecondCallHitsWithoutLoader() {
    Function<BearerIdentityKey, BearerIdentity> loader = loaderReturning(futureIdentity());

    BearerIdentityLookupResult first = cache.get(KEY, loader);

    assertThat(first.hit()).isFalse();

    BearerIdentityLookupResult second = cache.get(KEY, loader);

    assertThat(second.hit()).isTrue();

    verify(loader, times(1)).apply(KEY);
  }

  @Test
  void get_identityFieldsEqualAcrossCalls() {
    BearerIdentity identity = futureIdentity();
    Function<BearerIdentityKey, BearerIdentity> loader = loaderReturning(identity);

    BearerIdentityLookupResult first = cache.get(KEY, loader);
    BearerIdentityLookupResult second = cache.get(KEY, loader);

    assertThat(first.identity()).isEqualTo(identity);
    assertThat(second.identity()).isEqualTo(identity);
  }

  @Test
  void get_nullLoaderResult_returnsNullMissAndReloads() {
    Function<BearerIdentityKey, BearerIdentity> loader = loaderReturning(null);

    BearerIdentityLookupResult first = cache.get(KEY, loader);

    assertThat(first.identity()).isNull();
    assertThat(first.hit()).isFalse();

    BearerIdentityLookupResult second = cache.get(KEY, loader);

    assertThat(second.identity()).isNull();
    assertThat(second.hit()).isFalse();
    verify(loader, times(2)).apply(KEY);
  }

  @Test
  void get_loadedValueWithPastExpiresAt_notCached() {
    Function<BearerIdentityKey, BearerIdentity> loader =
        loaderReturning(identity(Instant.now().minusSeconds(60)));

    BearerIdentityLookupResult first = cache.get(KEY, loader);

    assertThat(first.identity()).isNull();
    assertThat(first.hit()).isFalse();

    cache.get(KEY, loader);

    verify(loader, times(2)).apply(KEY);
  }

  @Test
  void get_entryRemovedBetweenReads_loaderInvoked_countsAsMissEvenWhenIdentityReturned() {

    cache.get(KEY, loaderReturning(futureIdentity()));

    typedCache.invalidate(KEY, InvalidationReason.LOGOUT);

    Function<BearerIdentityKey, BearerIdentity> loader =
        invalidatingLoaderReturning(futureIdentity());

    BearerIdentityLookupResult result = cache.get(KEY, loader);

    verify(loader, times(1)).apply(KEY);
    assertThat(result.identity()).isNotNull();
    assertThat(result.hit()).isFalse();
  }

  @Test
  void newTypedCache_registersMetricsUnderBearerCachePrefix() {
    assertThat(registry.getMeters()).isNotEmpty();
    assertThat(registry.getMeters())
        .allSatisfy(meter -> assertThat(meter.getId().getName()).startsWith(METRIC_PREFIX));
  }

  @Test
  void get_cacheFailure_propagatesSameException() {
    RuntimeException failure = new IllegalStateException("cache failed");
    TypedCache<BearerIdentityKey, BearerIdentity> failing = failingCache(failure);
    CachingBearerIdentityCache caching =
        new CachingBearerIdentityCache(failing, new AfterCommitInvalidation(failing));
    Function<BearerIdentityKey, BearerIdentity> loader = loaderReturning(futureIdentity());

    RuntimeException thrown = assertThrows(RuntimeException.class, () -> caching.get(KEY, loader));

    assertSame(failure, thrown);
    verify(loader, never()).apply(any());
  }

  @SuppressWarnings("unchecked")
  private static TypedCache<BearerIdentityKey, BearerIdentity> failingCache(
      RuntimeException failure) {
    TypedCache<BearerIdentityKey, BearerIdentity> typedCache = mock(TypedCache.class);
    when(typedCache.get(any(BearerIdentityKey.class), any())).thenThrow(failure);
    return typedCache;
  }

  @SuppressWarnings("unchecked")
  private static Function<BearerIdentityKey, BearerIdentity> loaderReturning(
      BearerIdentity identity) {
    Function<BearerIdentityKey, BearerIdentity> loader = mock(Function.class);
    when(loader.apply(KEY)).thenReturn(identity);
    return loader;
  }

  @SuppressWarnings("unchecked")
  private Function<BearerIdentityKey, BearerIdentity> invalidatingLoaderReturning(
      BearerIdentity identity) {
    Function<BearerIdentityKey, BearerIdentity> loader = mock(Function.class);
    when(loader.apply(KEY))
        .thenAnswer(
            invocation -> {
              typedCache.invalidate(KEY, InvalidationReason.LOGOUT);
              return identity;
            });
    return loader;
  }

  private static BearerIdentity futureIdentity() {
    return identity(Instant.now().plusSeconds(3600));
  }

  private static BearerIdentity identity(Instant expiresAt) {
    return new BearerIdentity(
        BearerIdentity.SCHEMA_VERSION, "user-1", "alice", UserRole.USER, "tenant-1", expiresAt);
  }
}
