/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import java.util.Map;

@JsonTypeName("seed-order-test")
public class SeedOrderTestSpec extends SlotSpec {

  private final List<Map<String, Object>> seedDocs;

  @JsonCreator
  public SeedOrderTestSpec(@JsonProperty("seedDocs") List<Map<String, Object>> seedDocs) {
    this.seedDocs = seedDocs;
  }

  @Override
  public String category() {
    return "seed-order-test";
  }

  @Override
  public String resourceName(String slotId) {
    return "res-seed-order";
  }

  @JsonProperty("seedDocs")
  public List<Map<String, Object>> seedDocs() {
    return seedDocs;
  }
}
