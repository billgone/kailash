/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.kailash.engine.auth.AuthProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BearerIdentityCacheConfig {

  @Bean
  @ConditionalOnProperty(
      name = "kailash.auth.bearer-cache.enabled",
      havingValue = "true",
      matchIfMissing = true)
  TypedCache<BearerIdentityKey, BearerIdentity> bearerIdentityTypedCache(
      AuthProperties properties, MeterRegistry registry) {
    return CachingBearerIdentityCache.newTypedCache(
        properties.getBearerCache().getMaximumSize(), registry);
  }

  @Bean
  BearerIdentityCache bearerIdentityCache(
      ObjectProvider<TypedCache<BearerIdentityKey, BearerIdentity>> typedCacheProvider) {
    TypedCache<BearerIdentityKey, BearerIdentity> cache = typedCacheProvider.getIfAvailable();
    if (cache == null) {
      return new PassThroughBearerIdentityCache();
    }
    return new CachingBearerIdentityCache(cache, new AfterCommitInvalidation(cache));
  }
}
