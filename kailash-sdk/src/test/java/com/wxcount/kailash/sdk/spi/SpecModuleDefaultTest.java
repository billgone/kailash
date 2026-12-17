/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

class SpecModuleDefaultTest {

  @Test
  void seedSpecType_defaultIsNull() {
    SpecModule module =
        new SpecModule() {
          @Override
          public Class<? extends SlotSpec> slotSpecType() {
            return null;
          }

          @Override
          public Class<? extends ResourceConnection> connectionType() {
            return null;
          }

          @Override
          public Map<String, String> urlsOf(
              ResourceConnection connection, SlotCredentials credentials) {
            return Map.of();
          }

          @Override
          public String description() {
            return "Test stub module: pins the seedSpecType null default, no real resource"
                + " semantics.";
          }

          @Override
          public String usage() {
            return "Only for unit-testing this interface's default methods; never acquirable.";
          }
        };
    assertNull(module.seedSpecType());
  }
}
