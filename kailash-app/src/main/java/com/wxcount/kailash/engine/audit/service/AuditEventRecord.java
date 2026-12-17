/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;

public final class AuditEventRecord {

  public static final String OUTCOME_SUCCESS = "SUCCESS";

  public static final String OUTCOME_FAILURE = "FAILURE";

  private final AuditEventType eventType;
  private final String outcome;
  private final String slotId;
  private final String category;
  private final String callerApp;
  private final String callerRun;
  private final String operator;
  private final String ownerUserId;
  private final String tenantId;
  private final String agentId;
  private final String executionPool;
  private final TriggerSource triggerSource;
  private final String failureReason;
  private final Long durationMs;
  private final String resourceName;
  private final String snapshotId;
  private final Long slotLifetimeMs;
  private final String detailJson;
  private final String clientIp;

  private AuditEventRecord(Builder builder) {
    this.eventType = builder.eventType;
    this.outcome = builder.outcome;
    this.slotId = builder.slotId;
    this.category = builder.category;
    this.callerApp = builder.callerApp;
    this.callerRun = builder.callerRun;
    this.operator = builder.operator;
    this.ownerUserId = builder.ownerUserId;
    this.tenantId = builder.tenantId;
    this.agentId = builder.agentId;
    this.executionPool = builder.executionPool;
    this.triggerSource = builder.triggerSource;
    this.failureReason = builder.failureReason;
    this.durationMs = builder.durationMs;
    this.resourceName = builder.resourceName;
    this.snapshotId = builder.snapshotId;
    this.slotLifetimeMs = builder.slotLifetimeMs;
    this.detailJson = builder.detailJson;
    this.clientIp = builder.clientIp;
  }

  public static Builder builder() {
    return new Builder();
  }

  public AuditEventType eventType() {
    return eventType;
  }

  public String outcome() {
    return outcome;
  }

  public String slotId() {
    return slotId;
  }

  public String category() {
    return category;
  }

  public String callerApp() {
    return callerApp;
  }

  public String callerRun() {
    return callerRun;
  }

  public String operator() {
    return operator;
  }

  public String ownerUserId() {
    return ownerUserId;
  }

  public String tenantId() {
    return tenantId;
  }

  public String agentId() {
    return agentId;
  }

  public String executionPool() {
    return executionPool;
  }

  public TriggerSource triggerSource() {
    return triggerSource;
  }

  public String failureReason() {
    return failureReason;
  }

  public Long durationMs() {
    return durationMs;
  }

  public String resourceName() {
    return resourceName;
  }

  public String snapshotId() {
    return snapshotId;
  }

  public Long slotLifetimeMs() {
    return slotLifetimeMs;
  }

  public String detailJson() {
    return detailJson;
  }

  public String clientIp() {
    return clientIp;
  }

  @SuppressWarnings("PMD.TooManyFields")
  public static final class Builder {

    private AuditEventType eventType;
    private String outcome;
    private String slotId;
    private String category;
    private String callerApp;
    private String callerRun;
    private String operator;
    private String ownerUserId;
    private String tenantId;
    private String agentId;
    private String executionPool;
    private TriggerSource triggerSource;
    private String failureReason;
    private Long durationMs;
    private String resourceName;
    private String snapshotId;
    private Long slotLifetimeMs;
    private String detailJson;
    private String clientIp;

    private Builder() {

    }

    public Builder eventType(AuditEventType eventType) {
      this.eventType = eventType;
      return this;
    }

    public Builder outcome(String outcome) {
      this.outcome = outcome;
      return this;
    }

    public Builder slotId(String slotId) {
      this.slotId = slotId;
      return this;
    }

    public Builder category(String category) {
      this.category = category;
      return this;
    }

    public Builder callerApp(String callerApp) {
      this.callerApp = callerApp;
      return this;
    }

    public Builder callerRun(String callerRun) {
      this.callerRun = callerRun;
      return this;
    }

    public Builder operator(String operator) {
      this.operator = operator;
      return this;
    }

    public Builder ownerUserId(String ownerUserId) {
      this.ownerUserId = ownerUserId;
      return this;
    }

    public Builder tenantId(String tenantId) {
      this.tenantId = tenantId;
      return this;
    }

    public Builder agentId(String agentId) {
      this.agentId = agentId;
      return this;
    }

    public Builder executionPool(String executionPool) {
      this.executionPool = executionPool;
      return this;
    }

    public Builder triggerSource(TriggerSource triggerSource) {
      this.triggerSource = triggerSource;
      return this;
    }

    public Builder failureReason(String failureReason) {
      this.failureReason = failureReason;
      return this;
    }

    public Builder durationMs(Long durationMs) {
      this.durationMs = durationMs;
      return this;
    }

    public Builder resourceName(String resourceName) {
      this.resourceName = resourceName;
      return this;
    }

    public Builder snapshotId(String snapshotId) {
      this.snapshotId = snapshotId;
      return this;
    }

    public Builder slotLifetimeMs(Long slotLifetimeMs) {
      this.slotLifetimeMs = slotLifetimeMs;
      return this;
    }

    public Builder detailJson(String detailJson) {
      this.detailJson = detailJson;
      return this;
    }

    public Builder clientIp(String clientIp) {
      this.clientIp = clientIp;
      return this;
    }

    public AuditEventRecord build() {
      return new AuditEventRecord(this);
    }
  }
}
