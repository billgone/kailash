/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.kailash.engine.auth.AuthProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.core.type.AnnotatedTypeMetadata;

@Configuration
public class BearerIdentityCacheConfig {

  static final String ENABLED_PROPERTY = "kailash.auth.bearer-cache.enabled";

  static final class EnabledRelaxedBooleanCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      String value = context.getEnvironment().getProperty(ENABLED_PROPERTY);
      if (value == null) {
        return true;
      }
      try {
        return Boolean.TRUE.equals(
            ApplicationConversionService.getSharedInstance().convert(value, Boolean.class));
      } catch (ConversionFailedException ex) {
        return false;
      }
    }
  }

  @Bean
  @Conditional(EnabledRelaxedBooleanCondition.class)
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
