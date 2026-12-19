/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

public enum AgentMetricsPullTrigger {

  SCHEDULED("scheduled"),

  REGISTER("register"),

  MANUAL("manual");

  private final String wireName;

  AgentMetricsPullTrigger(String wireName) {
    this.wireName = wireName;
  }

  public String wireName() {
    return wireName;
  }
}
