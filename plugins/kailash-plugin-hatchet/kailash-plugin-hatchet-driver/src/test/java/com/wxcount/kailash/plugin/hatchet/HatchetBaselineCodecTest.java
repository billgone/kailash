/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.plugin.hatchet.driver.HatchetBaseline;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetBaselineCodec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HatchetBaselineCodecTest {

  @Test
  void roundtrip_typical() {

    HatchetBaseline baseline =
        new HatchetBaseline(
            List.of("cron-1", "cron-2"), List.of("sched-1"), List.of("rl-key-1", "rl-key-2"));
    assertThat(HatchetBaselineCodec.decode(HatchetBaselineCodec.encode(baseline)))
        .isEqualTo(baseline);
  }

  @Test
  void roundtrip_empty() {

    HatchetBaseline baseline = new HatchetBaseline(List.of(), List.of(), List.of());
    assertThat(HatchetBaselineCodec.decode(HatchetBaselineCodec.encode(baseline)))
        .isEqualTo(baseline);
  }

  @Test
  void roundtrip_specialCharsInRateLimitKey() {

    HatchetBaseline baseline =
        new HatchetBaseline(List.of(), List.of(), List.of("clé\"quoted\"\\slash\nnewline"));
    assertThat(HatchetBaselineCodec.decode(HatchetBaselineCodec.encode(baseline)).rateLimitKeys())
        .containsExactly("clé\"quoted\"\\slash\nnewline");
  }

  @Test
  void decode_garbagePayload_failFast() {

    assertThatThrownBy(() -> HatchetBaselineCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
