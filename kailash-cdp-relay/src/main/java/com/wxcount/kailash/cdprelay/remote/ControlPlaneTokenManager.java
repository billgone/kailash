/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Slf4j
final class ControlPlaneTokenManager {

  private static final String LOGIN_PATH = "/api/auth/login";

  private final RestClient restClient;
  private final String controlPlaneUsername;
  private final String controlPlanePassword;
  private final AtomicReference<String> serviceToken = new AtomicReference<>();
  private final ReentrantLock loginLock = new ReentrantLock();

  ControlPlaneTokenManager(
      RestClient restClient,
      String serviceToken,
      String controlPlaneUsername,
      String controlPlanePassword) {
    this.restClient = restClient;
    this.controlPlaneUsername = controlPlaneUsername;
    this.controlPlanePassword = controlPlanePassword;
    if (StringUtils.hasText(serviceToken)) {
      this.serviceToken.set(serviceToken);
    }
  }

  String authorization() {
    return "Bearer " + serviceToken();
  }

  boolean hasLoginCredentials() {
    return StringUtils.hasText(controlPlaneUsername) && StringUtils.hasText(controlPlanePassword);
  }

  void refresh() {
    loginLock.lock();
    try {
      loginLocked();
    } finally {
      loginLock.unlock();
    }
  }

  private String serviceToken() {
    String current = serviceToken.get();
    if (StringUtils.hasText(current)) {
      return current;
    }
    loginLock.lock();
    try {
      current = serviceToken.get();
      if (StringUtils.hasText(current)) {
        return current;
      }
      return loginLocked();
    } finally {
      loginLock.unlock();
    }
  }

  private String loginLocked() {
    if (!hasLoginCredentials()) {
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE,
          "control plane service token is missing and login credentials are not configured");
    }
    long startedNanos = System.nanoTime();
    try {
      LoginResult result =
          restClient
              .post()
              .uri(LOGIN_PATH)
              .contentType(MediaType.APPLICATION_JSON)
              .body(new LoginRequest(controlPlaneUsername, controlPlanePassword))
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneResponses.message(httpResponse, status);
                    throw new ServiceUnavailableException(
                        KailashErrorCode.SERVICE_UNAVAILABLE,
                        message != null
                            ? message
                            : "control plane login failed with HTTP " + status);
                  })
              .requiredBody(LoginResult.class);
      if (!StringUtils.hasText(result.token())) {
        throw new ServiceUnavailableException(
            KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login response has no token");
      }
      serviceToken.set(result.token());
      log.info(
          "[cdp-relay] control plane login succeeded, username={}, elapsedMs={}",
          controlPlaneUsername,
          elapsedMillis(startedNanos));
      return result.token();
    } catch (RestClientException e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] control plane login failed, elapsedMs={}", elapsedMillis(startedNanos), e);
      }
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login failed", e);
    }
  }

  private static long elapsedMillis(long startedNanos) {
    return (System.nanoTime() - startedNanos) / 1_000_000;
  }
}
