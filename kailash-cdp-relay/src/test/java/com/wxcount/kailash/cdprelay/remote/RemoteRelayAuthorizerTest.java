/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RemoteRelayAuthorizerTest {

  private static final Instant EXPIRES_AT = Instant.parse("2026-10-24T12:34:56Z");
  private static final RelayAuthorization AUTHORIZATION =
      new RelayAuthorization(
          "slot-1",
          "chrome",
          "context-1",
          "chrome-1",
          "http://chrome-1:9222",
          EXPIRES_AT,
          "user-1",
          "relay-user",
          UserRole.AGENT);

  @BeforeEach
  void setUp() {
    RelayCredentials.clear();
    AuthContext.clear();
  }

  @AfterEach
  void tearDown() {
    RelayCredentials.clear();
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "authorize success: raw credentials handed to client, six fields returned as"
          + " SlotView, principal triple backfilled into AuthContext")
  void authorizeReturnsSlotViewAndPopulatesAuthContext() {
    FakeDataplaneClient client = FakeDataplaneClient.returning(AUTHORIZATION);
    RemoteRelayAuthorizer authorizer = new RemoteRelayAuthorizer(client);
    RelayCredentials.set("Basic abc");

    RelayAuthorizer.SlotView view = authorizer.authorize("slot-1");

    assertThat(client.seenSlotId).isEqualTo("slot-1");
    assertThat(client.seenRawCredentials).isEqualTo("Basic abc");
    assertThat(view.slotId()).isEqualTo("slot-1");
    assertThat(view.category()).isEqualTo("chrome");
    assertThat(view.contextId()).isEqualTo("context-1");
    assertThat(view.instanceName()).isEqualTo("chrome-1");
    assertThat(view.chromeHttpBase()).isEqualTo("http://chrome-1:9222");
    assertThat(view.expiresAt()).isEqualTo(EXPIRES_AT);
    assertThat(AuthContext.get())
        .isEqualTo(new AuthContext.CurrentUser("user-1", "relay-user", UserRole.AGENT, null));
  }

  @Test
  @DisplayName(
      "no credentials extracted: null handed to client, no relay-side self-auth or" + " rejection")
  void authorizeWithoutCredentialsPassesNullToClient() {
    FakeDataplaneClient client = FakeDataplaneClient.returning(AUTHORIZATION);
    RemoteRelayAuthorizer authorizer = new RemoteRelayAuthorizer(client);

    authorizer.authorize("slot-1");

    assertThat(client.seenRawCredentials).isNull();
  }

  @Test
  @DisplayName(
      "client rejection: NotFoundException propagated as the same instance, AuthContext not"
          + " backfilled")
  void authorizeFailurePropagatesSameException() {
    NotFoundException failure = new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "slot missing");
    FakeDataplaneClient client = FakeDataplaneClient.throwing(failure);
    RemoteRelayAuthorizer authorizer = new RemoteRelayAuthorizer(client);

    assertThatThrownBy(() -> authorizer.authorize("slot-1")).isSameAs(failure);
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  private static final class FakeDataplaneClient extends DataplaneClient {

    private final RelayAuthorization result;
    private final RuntimeException failure;
    private String seenSlotId;
    private String seenRawCredentials;

    private FakeDataplaneClient(RelayAuthorization result, RuntimeException failure) {
      super("http://127.0.0.1:1", "unused", null, null, Duration.ofMillis(100));
      this.result = result;
      this.failure = failure;
    }

    static FakeDataplaneClient returning(RelayAuthorization result) {
      return new FakeDataplaneClient(result, null);
    }

    static FakeDataplaneClient throwing(RuntimeException failure) {
      return new FakeDataplaneClient(null, failure);
    }

    @Override
    public RelayAuthorization authorize(String slotId, String rawCredentials) {
      seenSlotId = slotId;
      seenRawCredentials = rawCredentials;
      if (failure != null) {
        throw failure;
      }
      return result;
    }
  }
}
