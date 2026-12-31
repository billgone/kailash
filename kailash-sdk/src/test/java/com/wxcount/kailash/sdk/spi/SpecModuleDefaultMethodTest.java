/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpecModuleDefaultMethodTest {

  private final SlotSpec spec =
      new SlotSpec() {
        @Override
        public String category() {
          return "stub";
        }

        @Override
        public String resourceName(String slotId) {
          return "res";
        }
      };

  private final SpecModule module =
      new SpecModule() {
        @Override
        public Class<? extends SlotSpec> slotSpecType() {
          return spec.getClass();
        }

        @Override
        public Class<? extends ResourceConnection> connectionType() {
          return ResourceConnection.class;
        }

        @Override
        public Map<String, String> urlsOf(
            ResourceConnection connection, SlotCredentials credentials) {
          return Map.of();
        }

        @Override
        public String description() {
          return "stub";
        }

        @Override
        public String usage() {
          return "stub";
        }
      };

  @Test
  void toShellSpec_defaultCarriesBaseShellFieldsOnly() {
    spec.setPrecreateResource(true);
    spec.setRequestedCredentials(new SlotCredentials("u", "p", null));
    spec.setVersion("8.4");
    ShellSpec shell = module.toShellSpec(spec);
    assertThat(shell.suffix()).isNull();
    assertThat(shell.precreateResource()).isTrue();
    assertThat(shell.requestedCredentials()).isEqualTo(spec.requestedCredentials());
    assertThat(shell.version()).isEqualTo("8.4");
    assertThat(shell.createSchemaPrivilege()).isNull();
    assertThat(shell.proxyPort()).isNull();
  }

  @Test
  void payloadType_defaultIsNull() {

    assertThat(module.payloadType()).isNull();
  }

  @Test
  void resourceSlotCount_defaultZero() {

    assertThat(module.resourceSlotCount()).isZero();
  }

  @Test
  void requiresBareHttpEndpoint_defaultIsFalse() {

    assertThat(module.requiresBareHttpEndpoint()).isFalse();
  }

  @Test
  void usesGroupHex_defaultIsFalse() {
    assertThat(module.usesGroupHex()).isFalse();
  }

  @Test
  void gaugeFields_defaultIsEmptyList() {

    assertThat(module.gaugeFields()).isEmpty();
  }

  @Test
  void toSeedPayload_defaultIsNull_bothForms() {
    assertThat(module.toSeedPayload(spec)).isNull();
    assertThat(
            module.toSeedPayload(
                spec,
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
                }))
        .isNull();
  }
}
