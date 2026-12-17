/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

public final class ClientTestSpecModule implements SpecModule {

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return ClientTestSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return ClientTestConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {
    return Map.of();
  }

  @Override
  public String description() {
    return "client-java test stub category (no real resource)";
  }

  @Override
  public String usage() {
    return "unit-test only";
  }
}
