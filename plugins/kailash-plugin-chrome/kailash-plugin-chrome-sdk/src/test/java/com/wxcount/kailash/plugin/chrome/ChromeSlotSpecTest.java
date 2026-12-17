/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ChromeSlotSpecTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(ChromeSlotSpec.class).build();

  @Test
  void category_shouldReturnChrome() {
    assertThat(new ChromeSlotSpec().category()).isEqualTo("chrome");
  }

  @Test
  void resourceName_shouldBeCtxPrefixedPlaceholder() {

    assertThat(new ChromeSlotSpec().resourceName("slot-123")).isEqualTo("ctx-slot-123");
  }

  @Test
  void seed_shouldBeNullByDefault() {
    assertThat(new ChromeSlotSpec().seed()).isNull();
  }

  @Test
  void deserialize_minimalPayload() throws Exception {
    String json =
        """
        {"category":"chrome","callerApp":"kailash-e2e","callerRun":"chrome-e2e"}
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertThat(spec).isInstanceOf(ChromeSlotSpec.class);
    ChromeSlotSpec chrome = (ChromeSlotSpec) spec;
    assertThat(chrome.category()).isEqualTo("chrome");
    assertThat(chrome.callerApp()).isEqualTo("kailash-e2e");
    assertThat(chrome.seed()).isNull();
  }

  @Test
  void serialize_roundTripPreservesCategoryAndCommonFields() throws Exception {
    ChromeSlotSpec original = new ChromeSlotSpec();
    original.setCallerApp("qc-e2e");
    original.setCallerRun("chrome-roundtrip");
    original.setTimeoutSeconds(3600);
    String json = mapper.writeValueAsString(original);
    ChromeSlotSpec roundTrip = (ChromeSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertThat(roundTrip.category()).isEqualTo("chrome");
    assertThat(roundTrip.callerApp()).isEqualTo("qc-e2e");
    assertThat(roundTrip.callerRun()).isEqualTo("chrome-roundtrip");
    assertThat(roundTrip.timeoutSeconds()).isEqualTo(3600);
  }

  @Test
  void proxyPort_shouldDefaultToNull() {

    assertThat(new ChromeSlotSpec().proxyPort()).isNull();
  }

  @Test
  void deserialize_withProxyPort() throws Exception {
    String json =
        """
        {"category":"chrome","callerApp":"kailash-e2e","callerRun":"chrome-e2e","proxyPort":11081}
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertThat(spec).isInstanceOf(ChromeSlotSpec.class);
    assertThat(((ChromeSlotSpec) spec).proxyPort()).isEqualTo(11081);
  }

  @Test
  void serialize_withProxyPort_roundTrips() throws Exception {
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setCallerApp("kailash-e2e");
    spec.setCallerRun("chrome-e2e");
    spec.setProxyPort(11081);
    String json = mapper.writeValueAsString(spec);
    SlotSpec back = mapper.readValue(json, SlotSpec.class);
    assertThat(((ChromeSlotSpec) back).proxyPort()).isEqualTo(11081);
  }
}
