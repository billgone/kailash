/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RelayRemotePropertiesTest {

  @Test
  void explicitTokenIsValidWithoutLoginCredentials() {
    assertThatCode(() -> properties("token", null, null).validate()).doesNotThrowAnyException();
  }

  @Test
  void loginCredentialsAreValidWithoutExplicitToken() {
    assertThatCode(() -> properties(null, "relay-agent", "secret").validate())
        .doesNotThrowAnyException();
  }

  @Test
  void explicitTokenTakesPriorityOverIncompleteLoginCredentials() {
    assertThatCode(() -> properties("token", "relay-agent", null).validate())
        .doesNotThrowAnyException();
  }

  @Test
  void missingEveryCredentialKeepsTokenRequiredFailure() {
    assertThatThrownBy(() -> properties(null, null, null).validate())
        .hasMessageContaining("control-plane-token must not be blank");
  }

  @ParameterizedTest
  @CsvSource({"relay-agent,,control-plane-password", ",secret,control-plane-username"})
  void partialLoginCredentialsFailFast(String username, String password, String expectedProperty) {
    assertThatThrownBy(() -> properties(null, username, password).validate())
        .hasMessageContaining(expectedProperty + " must not be blank");
  }

  private static RelayRemoteProperties properties(String token, String username, String password) {
    RelayRemoteProperties properties = new RelayRemoteProperties();
    properties.setControlPlaneUrl("http://kailash:18080");
    properties.setControlPlaneToken(token);
    properties.setControlPlaneUsername(username);
    properties.setControlPlanePassword(password);
    return properties;
  }
}
