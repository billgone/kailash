/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.agent")
public class EmbeddedAgentProperties {

  private boolean embedded;

  private String embeddedId = AgentSlotDriverResolver.EMBEDDED_AGENT_ID;

  private String embeddedConfig;

  public boolean isEmbedded() {
    return embedded;
  }

  public void setEmbedded(boolean embedded) {
    this.embedded = embedded;
  }

  public String getEmbeddedId() {
    return embeddedId;
  }

  public void setEmbeddedId(String embeddedId) {
    this.embeddedId = embeddedId;
  }

  public String getEmbeddedConfig() {
    return embeddedConfig;
  }

  public void setEmbeddedConfig(String embeddedConfig) {
    this.embeddedConfig = embeddedConfig;
  }
}
