/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.audit.service.ClientIpContext;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.cache.BearerIdentity;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityCache;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityKey;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityLookupResult;
import com.wxcount.kailash.engine.auth.cache.InvalidationReason;
import com.wxcount.kailash.engine.auth.repository.TokenEntity;
import com.wxcount.kailash.engine.auth.repository.TokenRepository;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AuthTokenService {

  static final Duration REVOKED_RETENTION = Duration.ofDays(7);

  private static final String DUMMY_PASSWORD_HASH =
      "$2a$10$zxh01UlTCRHgy9QrejmVJuEQ1rE8ZAE9toWfvmJNi3Nqeyv45IJhS";

  private final UserRepository userRepository;
  private final TokenRepository tokenRepository;
  private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
  private final SecureRandom secureRandom = new SecureRandom();
  private final AuthProperties properties;
  private final LoginRateLimiter loginRateLimiter;
  private final BearerIdentityCache bearerIdentityCache;
  private final KailashMetrics metrics;
  private final Clock clock;

  @Autowired
  public AuthTokenService(
      UserRepository userRepository,
      TokenRepository tokenRepository,
      AuthProperties properties,
      LoginRateLimiter loginRateLimiter,
      BearerIdentityCache bearerIdentityCache,
      KailashMetrics metrics) {
    this(
        userRepository,
        tokenRepository,
        properties,
        loginRateLimiter,
        bearerIdentityCache,
        metrics,
        Clock.systemUTC());
  }

  AuthTokenService(
      UserRepository userRepository,
      TokenRepository tokenRepository,
      AuthProperties properties,
      LoginRateLimiter loginRateLimiter,
      BearerIdentityCache bearerIdentityCache,
      KailashMetrics metrics,
      Clock clock) {
    this.userRepository = userRepository;
    this.tokenRepository = tokenRepository;
    this.properties = properties;
    this.loginRateLimiter = loginRateLimiter;
    this.bearerIdentityCache = bearerIdentityCache;
    this.metrics = metrics;
    this.clock = clock;
  }

  public UserEntity authenticateBasic(String username, String password) {

    String clientIp = ClientIpContext.get();
    if (clientIp != null) {

      loginRateLimiter.checkIp(clientIp);
      try {
        loginRateLimiter.check(clientIp, username);
      } catch (UnauthorizedException e) {

        loginRateLimiter.recordIpFailure(clientIp);
        throw e;
      }
    }
    UserEntity user = userRepository.findByUsername(username).orElse(null);
    if (user == null) {

      passwordEncoder.matches(password, DUMMY_PASSWORD_HASH);
      if (clientIp != null) {
        loginRateLimiter.recordFailure(clientIp, username);
        loginRateLimiter.recordIpFailure(clientIp);
      }
      throw new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS);
    }
    if (!passwordEncoder.matches(password, user.getPasswordHash())) {
      if (clientIp != null) {
        loginRateLimiter.recordFailure(clientIp, username);
        loginRateLimiter.recordIpFailure(clientIp);
      }
      throw new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS);
    }
    if (clientIp != null) {
      loginRateLimiter.clear(clientIp, username);
    }
    return user;
  }

  public LoginResult login(String username, String password) {
    UserEntity user = authenticateBasic(username, password);
    byte[] bytes = new byte[32];
    secureRandom.nextBytes(bytes);
    String token = HexFormat.of().formatHex(bytes);
    Instant now = clock.instant();
    Instant expiresAt = now.plus(properties.getTokenTtl());
    TokenEntity entity = new TokenEntity();
    entity.setTokenHash(sha256(token));
    entity.setUserId(user.getId());
    entity.setCreatedAt(now);
    entity.setExpiresAt(expiresAt);
    tokenRepository.save(entity);
    log.info(
        "[auth] login: username={}, userId={}, tokenExpiresAt={}",
        username,
        user.getId(),
        expiresAt);
    return new LoginResult(token, expiresAt);
  }

  public AuthContext.CurrentUser authenticateBearer(String token) {
    String outcome = "error";
    long start = System.nanoTime();
    try {
      BearerIdentityKey key = new BearerIdentityKey(sha256(token));
      BearerIdentityLookupResult result = bearerIdentityCache.get(key, this::loadBearerIdentity);
      BearerIdentity identity = result.identity();
      if (identity == null) {
        outcome = "rejected";
        throw new UnauthorizedException(AuthErrorCode.TOKEN_EXPIRED);
      }
      outcome = result.hit() ? "hit" : "miss";
      return new AuthContext.CurrentUser(
          identity.userId(), identity.username(), identity.role(), identity.tenantId());
    } finally {
      metrics.recordBearerAuth(Duration.ofNanos(System.nanoTime() - start), outcome);
    }
  }

  private BearerIdentity loadBearerIdentity(BearerIdentityKey key) {
    return tokenRepository
        .findBearerIdentity(key.tokenHash())
        .filter(row -> !row.expiresAt().isBefore(clock.instant()))
        .map(
            row ->
                new BearerIdentity(
                    BearerIdentity.SCHEMA_VERSION,
                    row.userId(),
                    row.username(),
                    row.role(),
                    row.tenantId(),
                    row.expiresAt()))
        .orElse(null);
  }

  public void logout(String token) {
    tokenRepository
        .findByTokenHash(sha256(token))
        .ifPresent(
            entity -> {
              stampRevoked(entity);
              bearerIdentityCache.invalidateTokenAfterCommit(
                  new BearerIdentityKey(entity.getTokenHash()), InvalidationReason.LOGOUT);
            });
  }

  private void stampRevoked(TokenEntity entity) {
    if (!entity.isRevoked()) {
      entity.setRevokedAt(clock.instant());
      tokenRepository.save(entity);
      log.info("[auth] logout: userId={}", entity.getUserId());
    }
  }

  public void revokeAllForUser(String userId, InvalidationReason reason) {
    for (TokenEntity entity : tokenRepository.findByUserId(userId)) {
      stampRevoked(entity);
    }
    bearerIdentityCache.invalidateUserAfterCommit(userId, reason);
  }

  public void sweepExpiredTokens() {
    Instant now = clock.instant();
    tokenRepository.deleteByExpiresAtBefore(now);
    tokenRepository.deleteByRevokedAtBefore(now.minus(REVOKED_RETENTION));
  }

  private static String sha256(String raw) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {

      throw new InternalErrorException(SystemErrorCode.INTERNAL_ERROR, "SHA-256 not available", e);
    }
  }
}
