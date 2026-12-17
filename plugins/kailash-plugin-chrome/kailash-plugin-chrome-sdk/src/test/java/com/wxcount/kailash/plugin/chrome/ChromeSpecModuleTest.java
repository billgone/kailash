/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChromeSpecModuleTest {

  private final ChromeSpecModule module = new ChromeSpecModule();

  @Test
  void slotSpecType_isChromeSlotSpec() {
    assertThat(module.slotSpecType()).isEqualTo(ChromeSlotSpec.class);
    assertThat(SlotSpec.class.isAssignableFrom(module.slotSpecType())).isTrue();
  }

  @Test
  void seedSpecType_defaultNull() {
    assertThat(module.seedSpecType()).isNull();
  }

  @Test
  void description_nonBlank() {
    assertThat(module.description()).isNotBlank();
    assertThat(module.description()).contains("Chrome");
  }

  @Test
  void usage_nonBlank() {
    assertThat(module.usage()).isNotBlank();
  }

  @Test
  void toShellSpec_baseFieldsPassThrough() {
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setPrecreateResource(Boolean.TRUE);
    spec.setRequestedCredentials(new SlotCredentials("u", "p", null));
    ShellSpec shell = module.toShellSpec(spec);
    assertThat(shell.suffix()).isNull();
    assertThat(shell.precreateResource()).isTrue();
    assertThat(shell.requestedCredentials()).isEqualTo(spec.requestedCredentials());
  }

  @Test
  void toShellSpec_proxyPortTranslated() {
    ChromeSlotSpec withProxy = new ChromeSlotSpec();
    withProxy.setProxyPort(1081);
    assertThat(module.toShellSpec(withProxy).proxyPort()).isEqualTo(1081);

    ChromeSlotSpec direct = new ChromeSlotSpec();
    assertThat(module.toShellSpec(direct).proxyPort()).isNull();
  }

  @Test
  void toSeedPayload_emptySeed_returnsNull() {
    assertThat(module.toSeedPayload(new ChromeSlotSpec())).isNull();
  }

  @Test
  void toSeedPayload_nonEmptySeed_rejected() {

    SeedSpec nonEmpty =
        new SeedSpec() {
          @Override
          public String category() {
            return "stub";
          }

          @Override
          public boolean isEmpty() {
            return false;
          }

          @Override
          public int seedEntryCount() {
            return 0;
          }
        };
    assertThatThrownBy(() -> module.toSeedPayload(new ChromeSlotSpec(), nonEmpty))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("chrome slots do not support seed");
  }

  @Test
  void toSeedPayload_specForm_nullSeed() {
    assertThat(module.toSeedPayload(new ChromeSlotSpec())).isNull();
  }

  @Test
  void toSeedPayload_specForm_alwaysNull() {

    assertThat(module.toSeedPayload(new ChromeSlotSpec())).isNull();
  }
}
