/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.service.AuthTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("LocalAuthProvider: mode default/local assembly, not assembled under external")
class AuthProviderAssemblyTest {

  private static ApplicationContextRunner runnerWith(String... propertyValues) {
    return new ApplicationContextRunner()
        .withBean(AuthTokenService.class, () -> mock(AuthTokenService.class))
        .withBean(AuthProperties.class, AuthProperties::new)
        .withUserConfiguration(LocalAuthProvider.class)
        .withPropertyValues(propertyValues);
  }

  @Test
  @DisplayName(
      "mode missing -> LocalAuthProvider assembled as the only AuthProvider (matchIfMissing=true)")
  void modeMissing_assemblesLocalProvider() {
    runnerWith( )
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(AuthProvider.class);
              assertThat(context).hasSingleBean(LocalAuthProvider.class);
            });
  }

  @Test
  @DisplayName("mode=local explicit -> LocalAuthProvider assembled as the only AuthProvider")
  void modeLocal_assemblesLocalProvider() {
    runnerWith("kailash.auth.mode=local")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(AuthProvider.class);
              assertThat(context).hasSingleBean(LocalAuthProvider.class);
            });
  }

  @Test
  @DisplayName(
      "mode=external -> LocalAuthProvider not assembled (matchIfMissing does not trigger; full"
          + " external assembly is covered in ExternalAuthProviderAssemblyTest)")
  void modeExternal_noProviderBean() {
    runnerWith("kailash.auth.mode=external")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBeanNamesForType(AuthProvider.class)).isEmpty();
            });
  }
}
