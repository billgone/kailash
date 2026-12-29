/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.kailash.agentcore.contract.ProductVersion;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class EngineVersionConfiguration {

  @Bean
  public ProductVersion engineVersion(BuildProperties buildProperties) {
    return ProductVersion.parse(buildProperties.getVersion());
  }
}
