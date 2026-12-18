/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PassThroughBearerIdentityCacheTest {

  private final PassThroughBearerIdentityCache cache = new PassThroughBearerIdentityCache();
  private final BearerIdentityKey key = new BearerIdentityKey("a".repeat(64));

  @Test
  void get_invokesLoaderOnceAndReturnsIdentityAsMiss() {
    BearerIdentity identity = identity();
    Function<BearerIdentityKey, BearerIdentity> loader = mockLoader();
    when(loader.apply(key)).thenReturn(identity);

    BearerIdentityLookupResult result = cache.get(key, loader);

    assertThat(result.identity()).isSameAs(identity);
    assertThat(result.hit()).isFalse();
    verify(loader).apply(key);
  }

  @Test
  void get_nullLoaderResult_returnsNullIdentity() {
    Function<BearerIdentityKey, BearerIdentity> loader = mockLoader();
    when(loader.apply(key)).thenReturn(null);

    BearerIdentityLookupResult result = cache.get(key, loader);

    assertThat(result.identity()).isNull();
    assertThat(result.hit()).isFalse();
  }

  @Test
  void get_loaderThrows_propagatesSameException() {
    RuntimeException failure = new IllegalStateException("loader failed");
    Function<BearerIdentityKey, BearerIdentity> loader = mockLoader();
    when(loader.apply(key)).thenThrow(failure);

    RuntimeException thrown = assertThrows(RuntimeException.class, () -> cache.get(key, loader));

    assertSame(failure, thrown);
  }

  @Test
  void invalidationMethods_doNothing() {
    assertDoesNotThrow(() -> cache.invalidateTokenAfterCommit(key, InvalidationReason.LOGOUT));
    assertDoesNotThrow(
        () -> cache.invalidateUserAfterCommit("user-1", InvalidationReason.PROFILE_UPDATED));
  }

  private static Function<BearerIdentityKey, BearerIdentity> mockLoader() {
    @SuppressWarnings("unchecked")
    Function<BearerIdentityKey, BearerIdentity> loader = mock(Function.class);
    return loader;
  }

  private static BearerIdentity identity() {
    return new BearerIdentity(
        BearerIdentity.SCHEMA_VERSION,
        "user-1",
        "alice",
        UserRole.USER,
        "tenant-1",
        Instant.parse("2026-12-18T12:00:00Z"));
  }
}
