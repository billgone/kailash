/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.kailash.engine.auth.AuthProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName(
    "BearerIdentityCacheConfig: bearer-cache.enabled drives caching vs pass-through assembly")
class BearerIdentityCacheConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(BearerIdentityCacheConfig.class)
          .withBean(AuthProperties.class)
          .withBean(SimpleMeterRegistry.class);

  @Test
  @DisplayName(
      "enabled=true -> TypedCache bean present, BearerIdentityCache is CachingBearerIdentityCache")
  void enabledTrue_assemblesCachingImplementation() {
    runner
        .withPropertyValues("kailash.auth.bearer-cache.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(TypedCache.class);
              assertThat(context.getBean(BearerIdentityCache.class))
                  .isInstanceOf(CachingBearerIdentityCache.class);
            });
  }

  @Test
  @DisplayName(
      "enabled=false -> no TypedCache bean, BearerIdentityCache is PassThroughBearerIdentityCache")
  void enabledFalse_fallsBackToPassThrough() {
    runner
        .withPropertyValues("kailash.auth.bearer-cache.enabled=false")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBeansOfType(TypedCache.class)).isEmpty();
              assertThat(context.getBean(BearerIdentityCache.class))
                  .isInstanceOf(PassThroughBearerIdentityCache.class);
            });
  }

  @Test
  @DisplayName(
      "enabled=yes (relaxed true) -> TypedCache bean present, BearerIdentityCache is CachingBearerIdentityCache")
  void enabledYes_relaxedTrueValue_assemblesCachingImplementation() {
    runner
        .withPropertyValues("kailash.auth.bearer-cache.enabled=yes")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(TypedCache.class);
              assertThat(context.getBean(BearerIdentityCache.class))
                  .isInstanceOf(CachingBearerIdentityCache.class);
            });
  }

  @Test
  @DisplayName(
      "enabled=no (relaxed false) -> no TypedCache bean, BearerIdentityCache is PassThroughBearerIdentityCache")
  void enabledNo_relaxedFalseValue_fallsBackToPassThrough() {
    runner
        .withPropertyValues("kailash.auth.bearer-cache.enabled=no")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBeansOfType(TypedCache.class)).isEmpty();
              assertThat(context.getBean(BearerIdentityCache.class))
                  .isInstanceOf(PassThroughBearerIdentityCache.class);
            });
  }

  @Test
  @DisplayName(
      "enabled=banana (not a boolean) -> condition rejects -> PassThroughBearerIdentityCache")
  void enabledNonBoolean_fallsBackToPassThrough() {

    runner
        .withPropertyValues("kailash.auth.bearer-cache.enabled=banana")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBeansOfType(TypedCache.class)).isEmpty();
              assertThat(context.getBean(BearerIdentityCache.class))
                  .isInstanceOf(PassThroughBearerIdentityCache.class);
            });
  }

  @Test
  @DisplayName("property missing -> same assembly as enabled=true (condition defaults to on)")
  void propertyMissing_behavesAsEnabled() {
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(TypedCache.class);
          assertThat(context.getBean(BearerIdentityCache.class))
              .isInstanceOf(CachingBearerIdentityCache.class);
        });
  }
}
