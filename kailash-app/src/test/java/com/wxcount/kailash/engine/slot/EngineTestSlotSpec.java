/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@JsonTypeName("engine-test")
public class EngineTestSlotSpec extends SlotSpec {

  @NotBlank private final String resourceName;
  @Valid private final SeedSpec seed;

  @JsonCreator
  public EngineTestSlotSpec(
      @JsonProperty("resourceName") String resourceName, @JsonProperty("seed") SeedSpec seed) {
    this.resourceName = resourceName;
    this.seed = seed;
  }

  @Override
  public String category() {
    return "engine-test";
  }

  @Override
  public String resourceName(String slotId) {
    return resourceName;
  }

  @JsonProperty("resourceName")
  public String resourceName() {
    return resourceName;
  }

  @Override
  @JsonProperty("seed")
  public SeedSpec seed() {
    return seed;
  }
}
