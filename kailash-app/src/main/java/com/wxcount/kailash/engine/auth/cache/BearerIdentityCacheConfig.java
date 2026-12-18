/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BearerIdentityCacheConfig {

  @Bean
  public BearerIdentityCache bearerIdentityCache() {
    return new PassThroughBearerIdentityCache();
  }
}
