/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

public final class DriverContractProfile {

  public enum LogsSupport {

    PAGED,

    EMPTY_PAGE,

    UNSUPPORTED
  }

  public enum StatsFailureStyle {

    SENTINEL,

    THROW,

    EITHER
  }

  private final boolean snapshot;
  private final boolean templateDistribution;
  private final LogsSupport logs;
  private final StatsFailureStyle statsFailure;
  private final boolean instanceless;
  private final boolean credentialsNullable;

  private DriverContractProfile(Builder builder) {
    this.snapshot = builder.snapshot;
    this.templateDistribution = builder.templateDistribution;
    this.logs = builder.logs;
    this.statsFailure = builder.statsFailure;
    this.instanceless = builder.instanceless;
    this.credentialsNullable = builder.credentialsNullable;
  }

  public boolean snapshot() {
    return snapshot;
  }

  public boolean templateDistribution() {
    return templateDistribution;
  }

  public LogsSupport logs() {
    return logs;
  }

  public StatsFailureStyle statsFailure() {
    return statsFailure;
  }

  public boolean instanceless() {
    return instanceless;
  }

  public boolean credentialsNullable() {
    return credentialsNullable;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {

    private boolean snapshot = false;
    private boolean templateDistribution = false;
    private LogsSupport logs = LogsSupport.UNSUPPORTED;
    private StatsFailureStyle statsFailure = StatsFailureStyle.EITHER;
    private boolean instanceless = false;
    private boolean credentialsNullable = false;

    private Builder() {}

    public Builder snapshot(boolean value) {
      this.snapshot = value;
      return this;
    }

    public Builder templateDistribution(boolean value) {
      this.templateDistribution = value;
      return this;
    }

    public Builder logs(LogsSupport value) {
      this.logs = value;
      return this;
    }

    public Builder statsFailure(StatsFailureStyle value) {
      this.statsFailure = value;
      return this;
    }

    public Builder instanceless(boolean value) {
      this.instanceless = value;
      return this;
    }

    public Builder credentialsNullable(boolean value) {
      this.credentialsNullable = value;
      return this;
    }

    public DriverContractProfile build() {
      return new DriverContractProfile(this);
    }
  }
}
