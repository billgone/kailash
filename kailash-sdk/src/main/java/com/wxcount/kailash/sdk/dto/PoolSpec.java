/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/** Client pool switches. Both fields are tri-state: null follows server and agent configuration. */
public record PoolSpec(
    @Schema(
            description =
                "Empty resource pool selection; null follows server and agent configuration.")
        Boolean empty,
    @Schema(
            description =
                "Initialized resource pool selection; null follows server and agent configuration.")
        Boolean initialized) {

  @JsonProperty("empty")
  public Boolean empty() {
    return empty;
  }

  @JsonProperty("initialized")
  public Boolean initialized() {
    return initialized;
  }
}
