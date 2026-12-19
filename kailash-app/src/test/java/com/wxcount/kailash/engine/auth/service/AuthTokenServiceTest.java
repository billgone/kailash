/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.audit.service.ClientIpContext;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.cache.BearerIdentity;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityCache;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityKey;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityLookupResult;
import com.wxcount.kailash.engine.auth.cache.InvalidationReason;
import com.wxcount.kailash.engine.auth.cache.PassThroughBearerIdentityCache;
import com.wxcount.kailash.engine.auth.repository.BearerIdentityRow;
import com.wxcount.kailash.engine.auth.repository.TokenEntity;
import com.wxcount.kailash.engine.auth.repository.TokenRepository;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.LoginResult;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthTokenServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");

  @Mock UserRepository userRepository;
  @Mock TokenRepository tokenRepository;
  @Mock AuthProperties properties;
  @Mock LoginRateLimiter loginRateLimiter;
  @Mock BearerIdentityCache bearerIdentityCache;
  @Mock KailashMetrics metrics;

  private AuthTokenService service;

  @BeforeEach
  void setUp() {
    service =
        new AuthTokenService(
            userRepository,
            tokenRepository,
            properties,
            loginRateLimiter,
            bearerIdentityCache,
            metrics,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

  @AfterEach
  void clearClientIp() {
    ClientIpContext.clear();
  }

  private UserEntity user(String name, UserRole role, String rawPassword) {
    UserEntity u = new UserEntity();
    u.setId("u1");
    u.setUsername(name);
    u.setPasswordHash(encoder.encode(rawPassword));
    u.setRole(role);
    return u;
  }

  private static BearerIdentityRow row(
      String token, Instant expiresAt, String username, UserRole role, String tenantId) {
    return new BearerIdentityRow(sha256(token), expiresAt, "u1", username, role, tenantId);
  }

  @Test
  void authenticateBasic_validPassword_returnsUser() {
    when(userRepository.findByUsername("root"))
        .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
    assertNotNull(service.authenticateBasic("root", "pw123456"));
  }

  @Test
  void revokedRetention_is7Days() {
    assertThat(AuthTokenService.REVOKED_RETENTION).isEqualTo(Duration.ofDays(7));
  }

  @Test
  void authenticateBasic_wrongPassword_throwsBadCredentials() {
    when(userRepository.findByUsername("root"))
        .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
    UnauthorizedException ex =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBasic("root", "wrong"));

    assertEquals("AUTH-1002", ex.getErrorCode().code());
  }

  @Test
  void authenticateBasic_unknownUser_sameErrorAsWrongPassword() {
    when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());
    UnauthorizedException ex =
        assertThrows(
            UnauthorizedException.class, () -> service.authenticateBasic("nobody", "whatever"));
    assertEquals("AUTH-1002", ex.getErrorCode().code());
  }

  @Test
  void authenticateBasic_unknownUserAndWrongPassword_bothFailWithSameCode() {
    when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());
    UnauthorizedException unknown =
        assertThrows(
            UnauthorizedException.class, () -> service.authenticateBasic("nobody", "whatever"));

    when(userRepository.findByUsername("root"))
        .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
    UnauthorizedException wrongPassword =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBasic("root", "wrong"));

    assertEquals("AUTH-1002", unknown.getErrorCode().code());
    assertEquals(unknown.getErrorCode(), wrongPassword.getErrorCode());
  }

  @Test
  void authenticateBasic_fiveFailuresSameIp_thenLockedWithBadCredentials() {
    ClientIpContext.set("10.1.1.1");
    try {
      AuthTokenService rateLimited = serviceWithRealLimiter();
      when(userRepository.findByUsername("root"))
          .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
      for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
        UnauthorizedException fail =
            assertThrows(
                UnauthorizedException.class, () -> rateLimited.authenticateBasic("root", "wrong"));
        assertEquals("AUTH-1002", fail.getErrorCode().code());
      }

      UnauthorizedException locked =
          assertThrows(
              UnauthorizedException.class, () -> rateLimited.authenticateBasic("root", "pw123456"));
      assertEquals("AUTH-1002", locked.getErrorCode().code());
    } finally {
      ClientIpContext.clear();
    }
  }

  @Test
  void authenticateBasic_clientIpNull_notRateLimited() {

    ClientIpContext.clear();
    AuthTokenService rateLimited = serviceWithRealLimiter();
    when(userRepository.findByUsername("root"))
        .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
    for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
      assertThrows(
          UnauthorizedException.class, () -> rateLimited.authenticateBasic("root", "wrong"));
    }
    assertNotNull(rateLimited.authenticateBasic("root", "pw123456"));
  }

  @Test
  void authenticateBasic_successWithClientIp_limiterCheckedAndCleared() {
    ClientIpContext.set("10.2.2.2");
    try {
      when(userRepository.findByUsername("root"))
          .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
      assertNotNull(service.authenticateBasic("root", "pw123456"));
      verify(loginRateLimiter).check("10.2.2.2", "root");
      verify(loginRateLimiter).clear("10.2.2.2", "root");

      verify(loginRateLimiter, never()).recordFailure( anyString(), anyString());

    } finally {
      ClientIpContext.clear();
    }
  }

  @Test
  void authenticateBasic_wrongPasswordWithClientIp_recordsFailure() {
    ClientIpContext.set("10.3.3.3");
    try {
      when(userRepository.findByUsername("root"))
          .thenReturn(Optional.of(user("root", UserRole.ROOT, "pw123456")));
      assertThrows(UnauthorizedException.class, () -> service.authenticateBasic("root", "wrong"));
      verify(loginRateLimiter).checkIp("10.3.3.3");
      verify(loginRateLimiter).check("10.3.3.3", "root");
      verify(loginRateLimiter).recordFailure("10.3.3.3", "root");
      verify(loginRateLimiter).recordIpFailure("10.3.3.3");

      verify(loginRateLimiter, never()).clear( anyString(), anyString());

    } finally {
      ClientIpContext.clear();
    }
  }

  @Test
  void authenticateBasic_unknownUserWithClientIp_recordsFailure() {
    ClientIpContext.set("10.4.4.4");
    try {
      when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());
      assertThrows(
          UnauthorizedException.class, () -> service.authenticateBasic("nobody", "whatever"));
      verify(loginRateLimiter).checkIp("10.4.4.4");
      verify(loginRateLimiter).check("10.4.4.4", "nobody");
      verify(loginRateLimiter).recordFailure("10.4.4.4", "nobody");
      verify(loginRateLimiter).recordIpFailure("10.4.4.4");

      verify(loginRateLimiter, never()).clear( anyString(), anyString());

    } finally {
      ClientIpContext.clear();
    }
  }

  @Test
  void authenticateBasic_ipLocked_shortCircuitsBeforeUserLookupAndFailureRecording() {
    ClientIpContext.set("10.5.5.5");
    try {
      doThrow(new IpLockedException()).when(loginRateLimiter).checkIp("10.5.5.5");
      IpLockedException ex =
          assertThrows(
              IpLockedException.class, () -> service.authenticateBasic("root", "any-pass"));
      assertEquals("AUTH-1002", ex.getErrorCode().code());

      verify(loginRateLimiter, never()).check( anyString(), anyString());
      verify(loginRateLimiter, never()).recordFailure( anyString(), anyString());
      verify(loginRateLimiter, never()).recordIpFailure( anyString());
      verify(userRepository, never()).findByUsername( anyString());

    } finally {
      ClientIpContext.clear();
    }
  }

  @Test
  void authenticateBasic_sameUsernameRepeatedFailures_triggersIpLockedOn31stAttempt() {
    AuthTokenService realService = serviceWithRealLimiter();
    when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
    ClientIpContext.set("10.9.9.9");
    try {
      for (int i = 0; i < 30; i++) {
        UnauthorizedException ex =
            assertThrows(
                UnauthorizedException.class, () -> realService.authenticateBasic("alice", "wrong"));
        assertThat(ex).isNotInstanceOf(IpLockedException.class);
        assertEquals("AUTH-1002", ex.getErrorCode().code());
      }
      IpLockedException locked =
          assertThrows(
              IpLockedException.class, () -> realService.authenticateBasic("alice", "wrong"));
      assertEquals("AUTH-1002", locked.getErrorCode().code());
    } finally {
      ClientIpContext.clear();
    }
  }

  private AuthTokenService serviceWithRealLimiter() {
    return new AuthTokenService(
        userRepository,
        tokenRepository,
        properties,
        new LoginRateLimiter(mock(KailashMetrics.class)),
        bearerIdentityCache,
        mock(KailashMetrics.class),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private void stubCacheLoadThrough() {
    when(bearerIdentityCache.get(any(BearerIdentityKey.class), any()))
        .thenAnswer(
            invocation -> {
              Function<BearerIdentityKey, BearerIdentity> loader = invocation.getArgument(1);
              return BearerIdentityLookupResult.of(loader.apply(invocation.getArgument(0)), false);
            });
  }

  @Test
  void login_returnsTokenAndPersistsHash() {
    when(properties.getTokenTtl()).thenReturn(Duration.ofHours(12));
    when(userRepository.findByUsername("u"))
        .thenReturn(Optional.of(user("u", UserRole.USER, "pw123456")));

    LoginResult result = service.login("u", "pw123456");

    assertEquals(64, result.token().length());

    ArgumentCaptor<TokenEntity> captor = ArgumentCaptor.forClass(TokenEntity.class);
    verify(tokenRepository).save(captor.capture());
    TokenEntity persisted = captor.getValue();
    assertEquals(sha256(result.token()), persisted.getTokenHash());
    assertEquals("u1", persisted.getUserId());
    assertEquals(result.expiresAt(), persisted.getExpiresAt());
  }

  @Test
  void authenticateBearer_passThrough_neverHitsCache() {
    AuthTokenService passThroughService =
        new AuthTokenService(
            userRepository,
            tokenRepository,
            properties,
            loginRateLimiter,
            new PassThroughBearerIdentityCache(),
            metrics,
            Clock.fixed(NOW, ZoneOffset.UTC));
    String token = "pass-through-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.plus(1, ChronoUnit.HOURS), "u", UserRole.USER, null)));

    assertNotNull(passThroughService.authenticateBearer(token));
    assertNotNull(passThroughService.authenticateBearer(token));

    verify(tokenRepository, times(2)).findBearerIdentity(sha256(token));
  }

  @Test
  void authenticateBearer_validToken_returnsUser() {
    stubCacheLoadThrough();
    when(properties.getTokenTtl()).thenReturn(Duration.ofHours(12));
    when(userRepository.findByUsername("u"))
        .thenReturn(Optional.of(user("u", UserRole.USER, "pw123456")));
    LoginResult result = service.login("u", "pw123456");

    when(tokenRepository.findBearerIdentity(sha256(result.token())))
        .thenReturn(
            Optional.of(
                row(result.token(), NOW.plus(1, ChronoUnit.HOURS), "u", UserRole.USER, null)));

    AuthContext.CurrentUser current = service.authenticateBearer(result.token());

    assertEquals("u1", current.userId());
    assertEquals("u", current.username());
    assertEquals(UserRole.USER, current.role());
    assertNull(current.tenantId());
  }

  @Test
  void authenticateBearer_carriesTenantIdFromUserRow() {

    stubCacheLoadThrough();
    String token = "tenanted-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.plus(1, ChronoUnit.HOURS), "u", UserRole.USER, "tenant-a")));

    AuthContext.CurrentUser current = service.authenticateBearer(token);

    assertEquals("u1", current.userId());
    assertEquals("u", current.username());
    assertEquals("tenant-a", current.tenantId());
    assertEquals(UserRole.USER, current.role());
  }

  @Test
  void authenticateBearer_rootRowWithoutTenant_tenantIsNull() {
    stubCacheLoadThrough();
    String token = "root-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.plus(1, ChronoUnit.HOURS), "root", UserRole.ROOT, null)));

    assertNull(
        service.authenticateBearer(token).tenantId(), "ROOT is platform-level, tenant is null");
  }

  @Test
  void authenticateBearer_expiresAtExactlyNow_succeedsAndRecordsMiss() {
    stubCacheLoadThrough();
    String token = "expires-at-now-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW, "boundary-user", UserRole.USER, "tenant-boundary")));

    AuthContext.CurrentUser current = service.authenticateBearer(token);

    assertEquals("u1", current.userId());
    assertEquals("boundary-user", current.username());
    assertEquals(UserRole.USER, current.role());
    assertEquals("tenant-boundary", current.tenantId());
    verify(metrics).recordBearerAuth(any(Duration.class), eq("miss"));
  }

  @Test
  void authenticateBearer_expiredToken_throwsTokenExpired() {
    stubCacheLoadThrough();
    String token = "expired-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.minus(1, ChronoUnit.HOURS), "u", UserRole.USER, null)));

    UnauthorizedException ex =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBearer(token));
    assertEquals("AUTH-1003", ex.getErrorCode().code());
  }

  @Test
  void authenticateBearer_revokedToken_throwsTokenExpired() {
    stubCacheLoadThrough();
    String token = "revoked-token";
    when(tokenRepository.findBearerIdentity(sha256(token))).thenReturn(Optional.empty());

    UnauthorizedException ex =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBearer(token));
    assertEquals("AUTH-1003", ex.getErrorCode().code());
  }

  @Test
  void authenticateBearer_unknownToken_throwsTokenExpired() {
    stubCacheLoadThrough();
    String token = "ghost-token";
    when(tokenRepository.findBearerIdentity(sha256(token))).thenReturn(Optional.empty());

    UnauthorizedException ex =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBearer(token));
    assertEquals("AUTH-1003", ex.getErrorCode().code());
  }

  @Test
  void authenticateBearer_joinLookup_doesNotReadUserRepository() {
    stubCacheLoadThrough();
    String token = "join-lookup-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.plus(1, ChronoUnit.HOURS), "u", UserRole.USER, "tenant-a")));

    assertNotNull(service.authenticateBearer(token));

    verify(tokenRepository).findBearerIdentity(sha256(token));
    verifyNoInteractions(userRepository);
  }

  @Test
  void authenticateBearer_cacheHit_recordsHitDuration() {
    String token = "metrics-cache-hit-token";
    BearerIdentityCache cache = mock(BearerIdentityCache.class);
    BearerIdentity identity =
        new BearerIdentity(
            BearerIdentity.SCHEMA_VERSION,
            "u1",
            "u",
            UserRole.USER,
            "tenant-a",
            NOW.plus(1, ChronoUnit.HOURS));
    when(cache.get(any(BearerIdentityKey.class), any()))
        .thenReturn(BearerIdentityLookupResult.of(identity, true));
    AuthTokenService hitService =
        new AuthTokenService(
            userRepository,
            tokenRepository,
            properties,
            loginRateLimiter,
            cache,
            metrics,
            Clock.fixed(NOW, ZoneOffset.UTC));

    AuthContext.CurrentUser current = hitService.authenticateBearer(token);

    assertEquals("u1", current.userId());
    verify(metrics).recordBearerAuth(any(Duration.class), eq("hit"));
  }

  @Test
  void authenticateBearer_validToken_recordsMissDuration() {
    stubCacheLoadThrough();
    String token = "metrics-valid-token";
    when(tokenRepository.findBearerIdentity(sha256(token)))
        .thenReturn(
            Optional.of(row(token, NOW.plus(1, ChronoUnit.HOURS), "u", UserRole.USER, null)));

    assertNotNull(service.authenticateBearer(token));

    verify(metrics).recordBearerAuth(any(Duration.class), eq("miss"));
  }

  @Test
  void authenticateBearer_revokedToken_recordsRejectedDuration() {
    stubCacheLoadThrough();
    String token = "metrics-revoked-token";
    when(tokenRepository.findBearerIdentity(sha256(token))).thenReturn(Optional.empty());

    UnauthorizedException ex =
        assertThrows(UnauthorizedException.class, () -> service.authenticateBearer(token));

    assertEquals("AUTH-1003", ex.getErrorCode().code());
    verify(metrics).recordBearerAuth(any(Duration.class), eq("rejected"));
  }

  @Test
  void authenticateBearer_repositoryFailure_recordsErrorAndRethrows() {
    stubCacheLoadThrough();
    String token = "metrics-error-token";
    RuntimeException failure = new RuntimeException("token lookup failed");
    when(tokenRepository.findBearerIdentity(sha256(token))).thenThrow(failure);

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> service.authenticateBearer(token));

    assertSame(failure, thrown);
    verify(metrics).recordBearerAuth(any(Duration.class), eq("error"));
  }

  @Test
  void logout_stampsRevokedAt_idempotent() {
    String token = "logout-token";
    TokenEntity te = new TokenEntity();
    te.setTokenHash(sha256(token));
    te.setUserId("u1");
    te.setExpiresAt(NOW.plus(1, ChronoUnit.HOURS));
    when(tokenRepository.findByTokenHash(sha256(token))).thenReturn(Optional.of(te));

    service.logout(token);
    assertNotNull(te.getRevokedAt());
    verify(tokenRepository).save(te);
    verify(bearerIdentityCache)
        .invalidateTokenAfterCommit(
            new BearerIdentityKey(sha256(token)), InvalidationReason.LOGOUT);

    service.logout(token);
    verify(tokenRepository).save(te);
    verify(bearerIdentityCache, times(2))
        .invalidateTokenAfterCommit(
            new BearerIdentityKey(sha256(token)), InvalidationReason.LOGOUT);
  }

  @Test
  void logout_unknownToken_noop() {
    String token = "ghost-logout";
    when(tokenRepository.findByTokenHash(sha256(token))).thenReturn(Optional.empty());

    service.logout(token);

    verify(tokenRepository, never()).save( any( TokenEntity.class));
    verify(bearerIdentityCache, never()).invalidateTokenAfterCommit( any(), any());

  }

  @Test
  void revokeAllForUser_revokesEachToken_thenRegistersUserInvalidation() {
    TokenEntity a = tokenEntity("revoke-a");
    TokenEntity b = tokenEntity("revoke-b");
    when(tokenRepository.findByUserId("u1")).thenReturn(List.of(a, b));

    service.revokeAllForUser("u1", InvalidationReason.PASSWORD_CHANGED);

    assertNotNull(a.getRevokedAt());
    assertNotNull(b.getRevokedAt());
    verify(tokenRepository).save(a);
    verify(tokenRepository).save(b);
    verify(bearerIdentityCache)
        .invalidateUserAfterCommit("u1", InvalidationReason.PASSWORD_CHANGED);
  }

  @Test
  void revokeAllForUser_noTokens_stillRegistersUserInvalidation() {
    when(tokenRepository.findByUserId("u1")).thenReturn(List.of());

    service.revokeAllForUser("u1", InvalidationReason.PASSWORD_CHANGED);

    verify(tokenRepository, never()).save( any( TokenEntity.class));

    verify(bearerIdentityCache)
        .invalidateUserAfterCommit("u1", InvalidationReason.PASSWORD_CHANGED);
  }

  private static TokenEntity tokenEntity(String rawToken) {
    TokenEntity te = new TokenEntity();
    te.setTokenHash(sha256(rawToken));
    te.setUserId("u1");
    te.setExpiresAt(NOW.plus(1, ChronoUnit.HOURS));
    return te;
  }

  private static String sha256(String raw) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes()));
    } catch (NoSuchAlgorithmException e) {

      throw new IllegalStateException("SHA-256 not available", e);
    }
  }
}
