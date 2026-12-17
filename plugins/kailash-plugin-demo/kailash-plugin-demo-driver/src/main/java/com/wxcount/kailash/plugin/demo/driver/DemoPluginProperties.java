/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.demo")
public class DemoPluginProperties {

  private boolean instanceMode;

  public boolean isInstanceMode() {
    return instanceMode;
  }

  public void setInstanceMode(boolean instanceMode) {
    this.instanceMode = instanceMode;
  }
}
