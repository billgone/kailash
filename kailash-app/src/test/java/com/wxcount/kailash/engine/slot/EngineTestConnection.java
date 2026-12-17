/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;

@JsonTypeName("engine-test")
public class EngineTestConnection extends ResourceConnection {

  @Override
  public String category() {
    return "engine-test";
  }
}
