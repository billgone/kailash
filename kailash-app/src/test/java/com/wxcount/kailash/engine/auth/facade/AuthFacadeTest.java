/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.facade;

import com.wxcount.common.exception.SystemException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.service.AuthTokenService;
import com.wxcount.kailash.engine.auth.service.IpLockedException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

@DisplayName(
    "AuthFacade: external-mode login gate (501 MODE_EXTERNAL, ahead of password check and rate limiting)")
class AuthFacadeTest {

  private final AuthTokenService authTokenService = Mockito.mock(AuthTokenService.class);
  private final AuditService auditService = Mockito.mock(AuditService.class);

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  private AuthFacade facadeWithMode(String mode) {
    AuthProperties props = new AuthProperties();
    props.setMode(mode);
    return new AuthFacade(authTokenService, auditService, props);
  }

  @Test
  @DisplayName(
      "mode=external: both login and loginWithIp get 501 MODE_EXTERNAL (sdk contract path and HTTP"
          + " path share one gate)")
  void externalMode_login_rejected501() {
    AuthFacade facade = facadeWithMode("external");
    assertThatThrownBy(() -> facade.login("root", "any-password-1"))
        .isInstanceOf(SystemException.class)
        .satisfies(
            e ->
                assertThat(((SystemException) e).getErrorCode())
                    .isEqualTo(AuthErrorCode.MODE_EXTERNAL));
    assertThatThrownBy(() -> facade.loginWithIp("root", "any-password-1", "127.0.0.1"))
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName(
      "mode=external: the gate sits before the password check -- authTokenService is untouched"
          + " (rate limiting lives lower; a banned call never reaches the limiter)")
  void externalMode_gateBeforeRateLimiter() {
    assertThatThrownBy(
            () -> facadeWithMode("external").loginWithIp("root", "any-password-1", "127.0.0.1"))
        .isInstanceOf(SystemException.class);

    verifyNoInteractions(authTokenService);
  }

  @Test
  @DisplayName(
      "local (default control): gate not triggered -- passes through to authTokenService.login"
          + " (rate limiting lives inside authenticateBasic, pinned by its own UT/IT)")
  void localMode_gateNotTriggered() {

    Mockito.when(authTokenService.login(Mockito.any(), Mockito.any()))
        .thenReturn(new LoginResult("tok-local", Instant.parse("2026-10-07T00:00:00Z")));

    LoginResult result = facadeWithMode("local").loginWithIp("root", "pw-12345678", "127.0.0.1");

    assertThat(result).isNotNull();
    assertThat(result.token()).isEqualTo("tok-local");
    Mockito.verify(authTokenService).login("root", "pw-12345678");
  }

  @Test
  @DisplayName(
      "local-mode login audit: username with control chars/quotes/backslash -> detail_json valid"
          + " and round-trips faithfully")
  void loginWithIp_controlCharsInUsername_detailJsonValidAndRoundTrips() {
    Mockito.when(authTokenService.login(Mockito.any(), Mockito.any()))
        .thenReturn(new LoginResult("tok-1", Instant.parse("2026-10-07T00:00:00Z")));

    facadeWithMode("local").loginWithIp("a\nb\"c\\d", "pw-12345678", "10.0.0.1");

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    Mockito.verify(auditService).record(captor.capture());
    JsonNode detail = KailashMetaJson.mapper().readTree(captor.getValue().detailJson());
    assertThat(detail.get("username").asText()).isEqualTo("a\nb\"c\\d");
    assertThat(detail.get("ip").asText()).isEqualTo("10.0.0.1");
  }

  @Test
  @DisplayName("H3-2: IpLockedException skips LOGIN_FAILED audit and propagates 401")
  void loginWithIp_ipLocked_skipsLoginFailedAudit() {
    Mockito.when(authTokenService.login("alice", "wrong-pass")).thenThrow(new IpLockedException());
    AuthFacade facade = facadeWithMode("local");

    assertThatThrownBy(() -> facade.loginWithIp("alice", "wrong-pass", "198.51.100.7"))
        .isInstanceOf(IpLockedException.class);

    assertThatThrownBy(() -> facade.loginWithIp("alice", "wrong-pass", "198.51.100.7"))
        .isInstanceOf(IpLockedException.class);

    verifyNoInteractions(auditService);
  }

  @Test
  @DisplayName("ordinary UnauthorizedException still records LOGIN_FAILED audit")
  void loginWithIp_badCredentials_recordsLoginFailedAudit() {
    Mockito.when(authTokenService.login("alice", "wrong-pass"))
        .thenThrow(new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS));

    assertThatThrownBy(
            () -> facadeWithMode("local").loginWithIp("alice", "wrong-pass", "198.51.100.8"))
        .isInstanceOf(UnauthorizedException.class);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    Mockito.verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType().name()).isEqualTo("LOGIN_FAILED");
  }

  @Test
  @DisplayName("H3-2: warn ledger above IP_WARN_MAX_KEYS is opportunistically swept")
  @SuppressWarnings("unchecked")
  void ipWarnLedger_sweptWhenAboveMaxKeys() throws Exception {
    AuthFacade facade = facadeWithMode("local");
    Mockito.when(authTokenService.login(Mockito.any(), Mockito.any()))
        .thenThrow(new IpLockedException());

    java.lang.reflect.Field ledgerField = AuthFacade.class.getDeclaredField("lastIpWarn");
    ledgerField.setAccessible(true);
    java.util.concurrent.ConcurrentMap<String, java.time.Instant> ledger =
        (java.util.concurrent.ConcurrentMap<String, java.time.Instant>) ledgerField.get(facade);
    java.time.Instant stale = java.time.Instant.now().minus(java.time.Duration.ofMinutes(10));
    for (int i = 0; i < 10_001; i++) {
      ledger.put("10.0.0." + (i % 256) + ":" + i, stale);
    }

    assertThatThrownBy(() -> facade.loginWithIp("root", "wrong-pass", "10.9.9.9"))
        .isInstanceOf(UnauthorizedException.class);

    assertThat(ledger.size()).isLessThanOrEqualTo(10_000);
    assertThat(ledger).containsKey("10.9.9.9");
  }
}
