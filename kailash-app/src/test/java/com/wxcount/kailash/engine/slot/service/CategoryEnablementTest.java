/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.slot.repository.CategoryEnablementRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryEnablementTest {

  @Test
  @DisplayName(
      "env baseline defaults to false (no config - all disabled out of the box since 2026-08-29)")
  void envBaselineDefaultFalse() {
    CategoryEnablement enablement =
        new CategoryEnablement(
            new MockEnvironment(), LoopbackRepositories.categoryEnablementRepository());
    assertThat(enablement.isEnabled("postgresql")).isFalse();
  }

  @Test
  @DisplayName("env explicit true -> true (the only env enable path after the default flip)")
  void envExplicitTrueIsTrue() {
    MockEnvironment env =
        new MockEnvironment().withProperty("kailash.plugin.postgresql.enabled", "true");
    CategoryEnablement enablement =
        new CategoryEnablement(env, LoopbackRepositories.categoryEnablementRepository());
    assertThat(enablement.isEnabled("postgresql")).isTrue();
  }

  @Test
  @DisplayName("env explicit false -> false")
  void envExplicitFalseIsFalse() {
    MockEnvironment env =
        new MockEnvironment().withProperty("kailash.plugin.postgresql.enabled", "false");
    CategoryEnablement enablement =
        new CategoryEnablement(env, LoopbackRepositories.categoryEnablementRepository());
    assertThat(enablement.isEnabled("postgresql")).isFalse();
  }

  @Test
  @DisplayName("persisted override beats env (explicit env false beaten by stored override true)")
  void overrideBeatsEnv() {
    MockEnvironment env =
        new MockEnvironment().withProperty("kailash.plugin.mysql.enabled", "false");
    CategoryEnablement enablement =
        new CategoryEnablement(env, LoopbackRepositories.categoryEnablementRepository());
    enablement.setEnabled("mysql", true);
    assertThat(enablement.isEnabled("mysql")).isTrue();
  }

  @Test
  @DisplayName(
      "override written through one instance is read back through a fresh instance on the same repository (persistence semantics)")
  void overrideSurvivesInstanceRebuildOnSameStore() {
    CategoryEnablementRepository repository = LoopbackRepositories.categoryEnablementRepository();

    new CategoryEnablement(new MockEnvironment(), repository).setEnabled("postgresql", true);

    CategoryEnablement afterRestart = new CategoryEnablement(new MockEnvironment(), repository);
    assertThat(afterRestart.isEnabled("postgresql"))
        .as("override must survive an instance rebuild on the same repository (no env fallback)")
        .isTrue();
  }
}
