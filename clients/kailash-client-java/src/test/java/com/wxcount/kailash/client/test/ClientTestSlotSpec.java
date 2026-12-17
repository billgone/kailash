/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;

@JsonTypeName("client-test")
final class ClientTestSlotSpec extends SlotSpec {

  private final String category;

  private ClientTestSlotSpec(String category) {
    this.category = category;
  }

  static ClientTestSlotSpec of(String category) {
    return new ClientTestSlotSpec(category);
  }

  @Override
  public String category() {
    return category;
  }

  @Override
  public String resourceName(String slotId) {
    return "test-resource-" + slotId;
  }
}
