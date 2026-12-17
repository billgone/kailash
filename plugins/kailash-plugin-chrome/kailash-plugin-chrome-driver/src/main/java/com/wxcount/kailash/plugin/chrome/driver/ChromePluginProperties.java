/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.plugin.chrome")
public class ChromePluginProperties {

  private String publicBaseUrl = "http://localhost:18080";

  private String tunnelHost = "kailash-tunnel";

  private int maxCapacity = 50;

  public String getPublicBaseUrl() {
    return publicBaseUrl;
  }

  public void setPublicBaseUrl(String publicBaseUrl) {
    this.publicBaseUrl = publicBaseUrl;
  }

  public String getTunnelHost() {
    return tunnelHost;
  }

  public void setTunnelHost(String tunnelHost) {
    this.tunnelHost = tunnelHost;
  }

  public int getMaxCapacity() {
    return maxCapacity;
  }

  public void setMaxCapacity(int maxCapacity) {
    this.maxCapacity = maxCapacity;
  }
}
