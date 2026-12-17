/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

public class EngineTestSpecModule implements SpecModule {

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return EngineTestSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return EngineTestConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return Map.of();
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return EngineTestSeedSpec.class;
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    if (spec instanceof EngineTestSlotSpec engineSpec) {
      return payloadOf(engineSpec.seed());
    }
    return null;
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return payloadOf(requestSeed);
  }

  private static SeedPayload payloadOf(SeedSpec seed) {
    return seed == null || seed.isEmpty() ? null : new EngineTestSeedPayload(seed);
  }

  @Override
  public String description() {
    return "Test fake module (engine-test): the category-unaware fixture registration for engine"
        + " state-machine/orchestration UTs, no real resource semantics.";
  }

  @Override
  public String usage() {
    return "Only feeds the hand-written SpecModuleRegistry of engine UTs; must not be acquired in a"
        + " real deployment.";
  }
}
