/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
public class AgentTokenClient {

  static final String LOGIN_PATH = "/api/auth/login";

  static final Duration REFRESH_MARGIN = Duration.ofHours(1);

  private final RestClient restClient;
  private final String username;
  private final String password;

  private final ReentrantLock lock = new ReentrantLock();
  private LoginResult cached;

  @SuppressWarnings("PMD.CloseResource")
  public AgentTokenClient(
      String controlPlaneUrl, String username, String password, Duration timeout) {
    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(timeout);
    this.restClient =
        RestClient.builder()
            .baseUrl(controlPlaneUrl)
            .requestFactory(requestFactory)

            .bufferContent((uri, method) -> true)
            .build();
    this.username = username;
    this.password = password;
  }

  public String authorizationHeader() {
    lock.lock();
    try {
      if (needsRefresh()) {
        try {
          cached = login();
        } catch (Exception e) {
          if (cached == null || Instant.now().isAfter(cached.expiresAt())) {
            throw e;
          }
          log.warn(
              "[kailash-agent] token refresh failed, keep current token until {}, retry next"
                  + " cycle",
              cached.expiresAt(),
              e);
        }
      }
      return "Bearer " + cached.token();
    } finally {
      lock.unlock();
    }
  }

  private boolean needsRefresh() {
    return cached == null || Instant.now().isAfter(cached.expiresAt().minus(REFRESH_MARGIN));
  }

  private LoginResult login() {
    long startedNanos = System.nanoTime();
    try {
      LoginResult result =
          restClient
              .post()
              .uri(LOGIN_PATH)
              .contentType(MediaType.APPLICATION_JSON)
              .body(new LoginRequest(username, password))
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    throw new ServiceUnavailableException(
                        KailashErrorCode.SERVICE_UNAVAILABLE,
                        "control plane login failed with HTTP " + status);
                  })
              .requiredBody(LoginResult.class);
      if (result.token() == null || result.token().isBlank()) {
        throw new ServiceUnavailableException(
            KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login response has no token");
      }
      log.info(
          "[kailash-agent] control plane login succeeded, username={}, expiresAt={}, elapsedMs={}",
          username,
          result.expiresAt(),
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos));
      return result;
    } catch (RestClientResponseException | ResourceAccessException e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[kailash-agent] control plane login failed, elapsedMs={}",
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
            e);
      }
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login failed", e);
    }
  }
}
