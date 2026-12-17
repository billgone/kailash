/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
@EnableConfigurationProperties(ChromePluginProperties.class)
public class ChromePluginAutoConfiguration {

  @Bean
  ChromeCdpAdmin chromeCdpAdmin(ChromePluginProperties properties) {
    return new ChromeCdpAdmin(properties);
  }

  @Bean
  ChromeSlotDriver chromeSlotDriver(
      InstanceCatalog catalog, ChromePluginProperties properties, ChromeCdpAdmin admin) {
    return new ChromeSlotDriver(catalog, properties, admin);
  }
}
