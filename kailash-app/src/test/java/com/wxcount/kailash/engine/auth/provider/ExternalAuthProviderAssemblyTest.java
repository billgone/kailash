/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.external.JwksVerifier;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.service.AuthTokenService;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName(
    "ExternalAuthProvider: assembled under mode=external (with JwksVerifier/RemoteUserDirectory),"
        + " not assembled under local")
class ExternalAuthProviderAssemblyTest {

  private static AuthProperties externalProps() {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIssuer("https://iam.example.test");
    props.getExternal().setAudience("tangka-user");
    props.getExternal().setJwksUrl("http://127.0.0.1:1/jwks");
    props.getExternal().setIamBaseUrl("http://127.0.0.1:1");
    props.getExternal().setIamToken("ut-iam-token");
    props.getExternal().setIamTenantCode("t-ut");
    return props;
  }

  private static ApplicationContextRunner runnerWith(
      AuthProperties props, String... propertyValues) {

    return new ApplicationContextRunner()
        .withBean(AuthTokenService.class, () -> mock(AuthTokenService.class))
        .withBean(AuthProperties.class, () -> props)
        .withBean(TenantRegistryService.class, () -> mock(TenantRegistryService.class))
        .withUserConfiguration(
            LocalAuthProvider.class,
            ExternalAuthProvider.class,
            JwksVerifier.class,
            RemoteUserDirectory.class)
        .withPropertyValues(propertyValues);
  }

  @Test
  @DisplayName(
      "mode=external + full key family -> ExternalAuthProvider + JwksVerifier +"
          + " RemoteUserDirectory assembled and the only AuthProvider (local not assembled)")
  void modeExternal_assemblesExternalProvider() {
    runnerWith(externalProps(), "kailash.auth.mode=external")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(AuthProvider.class);
              assertThat(context).hasSingleBean(ExternalAuthProvider.class);
              assertThat(context).hasSingleBean(JwksVerifier.class);
              assertThat(context).hasSingleBean(RemoteUserDirectory.class);
              assertThat(context).doesNotHaveBean(LocalAuthProvider.class);
            });
  }

  @Test
  @DisplayName(
      "mode missing -> ExternalAuthProvider/JwksVerifier/RemoteUserDirectory all not assembled"
          + " (zero change to local behavior)")
  void modeMissing_externalNotAssembled() {
    runnerWith(externalProps() )
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(AuthProvider.class);
              assertThat(context).hasSingleBean(LocalAuthProvider.class);
              assertThat(context).doesNotHaveBean(ExternalAuthProvider.class);
              assertThat(context).doesNotHaveBean(JwksVerifier.class);
              assertThat(context).doesNotHaveBean(RemoteUserDirectory.class);
            });
  }
}
