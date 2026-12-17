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
import com.wxcount.kailash.sdk.api.AuthApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class AuthFacade implements AuthApi {

  private static final Duration IP_WARN_INTERVAL = Duration.ofMinutes(1);

  private static final int IP_WARN_MAX_KEYS = 10_000;

  private final AuthTokenService authTokenService;
  private final AuditService auditService;
  private final AuthProperties properties;
  private final ConcurrentMap<String, Instant> lastIpWarn = new ConcurrentHashMap<>();

  public AuthFacade(
      AuthTokenService authTokenService, AuditService auditService, AuthProperties properties) {
    this.authTokenService = authTokenService;
    this.auditService = auditService;
    this.properties = properties;
  }

  @Override
  public LoginResult login(String username, String password) {
    return loginWithIp(username, password, "unknown");
  }

  public LoginResult loginWithIp(String username, String password, String clientIp) {
    if ("external".equals(properties.getMode())) {
      if (log.isDebugEnabled()) {
        log.debug("[auth-facade] external mode rejected login: username={}", username);
      }
      throw new SystemException(AuthErrorCode.MODE_EXTERNAL);
    }
    try {
      LoginResult result = authTokenService.login(username, password);

      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.LOGIN)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .operator(username)
              .triggerSource(TriggerSource.API)
              .clientIp(clientIp)
              .detailJson(loginDetailJson(username, clientIp))
              .build());
      return result;
    } catch (IpLockedException e) {

      warnIpLockedThrottled(clientIp);
      throw e;
    } catch (UnauthorizedException e) {

      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.LOGIN_FAILED)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .operator(username)
              .triggerSource(TriggerSource.API)
              .failureReason(AuthErrorCode.BAD_CREDENTIALS.messageKey())
              .clientIp(clientIp)
              .detailJson(loginDetailJson(username, clientIp))
              .build());
      throw e;
    }
  }

  @Override
  @Transactional
  public void logout(String token) {
    authTokenService.logout(token);

    String operator;
    try {
      operator = AuthContext.get().username();
    } catch (UnauthorizedException e) {
      operator = "unknown";
    }
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.LOGOUT)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(operator)
            .triggerSource(TriggerSource.API)
            .build());
  }

  @Transactional
  public void sweepExpiredTokens() {
    authTokenService.sweepExpiredTokens();
  }

  private void warnIpLockedThrottled(String clientIp) {
    String key = Objects.requireNonNullElse(clientIp, "unknown");
    Instant now = Instant.now();
    AtomicBoolean shouldLog = new AtomicBoolean(false);
    lastIpWarn.compute(
        key,
        (k, prev) -> {
          if (prev == null || !prev.plus(IP_WARN_INTERVAL).isAfter(now)) {
            shouldLog.set(true);
            return now;
          }
          return prev;
        });
    if (shouldLog.get()) {
      log.warn("[auth-facade] login rejected by IP failure gate (throttled): ip={}", key);
    }
    if (lastIpWarn.size() > IP_WARN_MAX_KEYS) {
      Instant cutoff = now.minus(IP_WARN_INTERVAL);
      lastIpWarn.entrySet().removeIf(entry -> entry.getValue().isBefore(cutoff));
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String loginDetailJson(String username, String clientIp) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("username", Objects.requireNonNullElse(username, ""));
    detail.put("ip", Objects.requireNonNullElse(clientIp, ""));
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }
}
