/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

public enum AgentMetricsPullReason {

  DISCONNECTED("disconnected"),

  TIMEOUT("timeout"),

  AGENT_ERROR("agent_error"),

  INVALID_SNAPSHOT("invalid_snapshot"),

  NOT_CONNECTED("not_connected"),

  EMBEDDED_AGENT("embedded_agent");

  private final String wireName;

  AgentMetricsPullReason(String wireName) {
    this.wireName = wireName;
  }

  public String wireName() {
    return wireName;
  }
}
