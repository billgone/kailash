/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitmqSpecModuleTest {

  private final RabbitmqSpecModule module = new RabbitmqSpecModule();

  @Test
  void reportsBothSpecTypes() {
    assertThat(module.slotSpecType()).isEqualTo(RabbitmqSlotSpec.class);
    assertThat(module.seedSpecType()).isEqualTo(RabbitmqSeedSpec.class);
  }

  @Test
  void discoverableViaServiceLoader() {
    assertThat(ServiceLoader.load(SpecModule.class)).anyMatch(m -> m instanceof RabbitmqSpecModule);
  }

  @Test
  void description_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.description().isBlank());
  }

  @Test
  void usage_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.usage().isBlank());
  }

  @Test
  void module_toShellSpec_delegatesToTranslator() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec(
            "logs-vhost",
            new RabbitmqSeedSpec(
                List.<RabbitmqSeedSpec.ExchangeDecl>of(),
                List.<RabbitmqSeedSpec.QueueDecl>of(),
                List.<RabbitmqSeedSpec.BindingDecl>of()));
    org.assertj.core.api.Assertions.assertThat(new RabbitmqSpecModule().toShellSpec(spec).suffix())
        .isEqualTo("logs-vhost");
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec(
            "logs-vhost",
            new RabbitmqSeedSpec(
                List.<RabbitmqSeedSpec.ExchangeDecl>of(),
                List.<RabbitmqSeedSpec.QueueDecl>of(),
                List.<RabbitmqSeedSpec.BindingDecl>of()));

    org.assertj.core.api.Assertions.assertThat(new RabbitmqSpecModule().toSeedPayload(spec))
        .isNull();
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    RabbitmqSlotSpec persisted =
        new RabbitmqSlotSpec(
            "logs-vhost",
            new RabbitmqSeedSpec(
                List.<RabbitmqSeedSpec.ExchangeDecl>of(),
                List.<RabbitmqSeedSpec.QueueDecl>of(),
                List.<RabbitmqSeedSpec.BindingDecl>of()));

    org.assertj.core.api.Assertions.assertThat(
            new RabbitmqSpecModule()
                .toSeedPayload(
                    persisted,
                    new RabbitmqSeedSpec(
                        List.<RabbitmqSeedSpec.ExchangeDecl>of(),
                        List.<RabbitmqSeedSpec.QueueDecl>of(),
                        List.<RabbitmqSeedSpec.BindingDecl>of())))
        .isNull();
  }

  @Test
  void payloadType_isRabbitmqSeedPayload() {

    assertThat(module.payloadType()).isEqualTo(RabbitmqSeedPayload.class);
    assertThat(SeedPayload.class.isAssignableFrom(module.payloadType())).isTrue();
  }
}
