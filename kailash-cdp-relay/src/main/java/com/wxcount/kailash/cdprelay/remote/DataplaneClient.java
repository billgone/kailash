/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAliveRequest;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAliveResponse;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorizeRequest;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class DataplaneClient {

  private static final String AUTHORIZE_PATH = "/api/internal/dataplane/cdp-relay/authorize";
  private static final String ALIVE_PATH = "/api/internal/dataplane/cdp-relay/alive";
  private static final String CATEGORIES_PATH = "/api/categories";
  private static final ParameterizedTypeReference<List<CategoryInfo>> CATEGORY_LIST =
      new ParameterizedTypeReference<>() {};

  private final RestClient restClient;
  private final ControlPlaneTokenManager tokenManager;

  @SuppressWarnings("PMD.CloseResource")
  public DataplaneClient(
      String controlPlaneUrl,
      String serviceToken,
      String controlPlaneUsername,
      String controlPlanePassword,
      Duration timeout) {
    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(timeout);
    this.restClient =
        RestClient.builder()
            .baseUrl(controlPlaneUrl)
            .requestFactory(requestFactory)

            .bufferContent((uri, method) -> true)
            .build();
    this.tokenManager =
        new ControlPlaneTokenManager(
            restClient, serviceToken, controlPlaneUsername, controlPlanePassword);
  }

  public RelayAuthorization authorize(String slotId, String rawCredentials) {
    return postOnce(
        AUTHORIZE_PATH,
        new RelayAuthorizeRequest(slotId),
        rawCredentials,
        RelayAuthorization.class);
  }

  public Set<String> alive(Collection<String> slotIds) {
    RelayAliveResponse response =
        post(
            ALIVE_PATH,
            new RelayAliveRequest(List.copyOf(slotIds)),
            tokenManager::authorization,
            RelayAliveResponse.class);
    return response.alive();
  }

  public List<CategoryInfo> categories() {
    return get(CATEGORIES_PATH, tokenManager::authorization, CATEGORY_LIST);
  }

  private <T> T post(
      String path, Object requestBody, Supplier<String> credentials, Class<T> responseType) {
    try {
      return postOnce(path, requestBody, credentials.get(), responseType);
    } catch (UnauthorizedException e) {
      if (!tokenManager.hasLoginCredentials()) {
        throw e;
      }
      log.info(
          "[cdp-relay] control plane request returned 401; login and retry once, path={}", path);
      tokenManager.refresh();
      return postOnce(path, requestBody, credentials.get(), responseType);
    }
  }

  private <T> T get(
      String path, Supplier<String> credentials, ParameterizedTypeReference<T> responseType) {
    try {
      return getOnce(path, credentials.get(), responseType);
    } catch (UnauthorizedException e) {
      if (!tokenManager.hasLoginCredentials()) {
        throw e;
      }
      log.info(
          "[cdp-relay] control plane request returned 401; login and retry once, path={}", path);
      tokenManager.refresh();
      return getOnce(path, credentials.get(), responseType);
    }
  }

  private <T> T postOnce(
      String path, Object requestBody, String credentials, Class<T> responseType) {
    RestClient.RequestBodySpec request =
        restClient.post().uri(path).contentType(MediaType.APPLICATION_JSON);
    if (StringUtils.hasText(credentials)) {
      request.header(HttpHeaders.AUTHORIZATION, credentials);
    }
    long startedNanos = System.nanoTime();
    if (log.isDebugEnabled()) {
      log.debug("[cdp-relay] control plane request start, path={}", path);
    }
    try {
      T response =
          request
              .body(requestBody)
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneResponses.message(httpResponse, status);
                    if (log.isDebugEnabled()) {
                      log.debug(
                          "[cdp-relay] control plane request rejected, path={}, status={}",
                          path,
                          status);
                    }
                    throw remoteException(status, message);
                  })
              .requiredBody(responseType);
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] control plane request succeeded, path={}, elapsedMs={}",
            path,
            elapsedMillis(startedNanos));
      }
      return response;
    } catch (ResourceAccessException e) {
      throw requestUnavailable(path, startedNanos, e);
    }
  }

  private <T> T getOnce(
      String path, String credentials, ParameterizedTypeReference<T> responseType) {
    RestClient.RequestHeadersSpec<?> request = restClient.get().uri(path);
    if (StringUtils.hasText(credentials)) {
      request.header(HttpHeaders.AUTHORIZATION, credentials);
    }
    long startedNanos = System.nanoTime();
    if (log.isDebugEnabled()) {
      log.debug("[cdp-relay] control plane request start, path={}", path);
    }
    try {
      T response =
          request
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneResponses.message(httpResponse, status);
                    if (log.isDebugEnabled()) {
                      log.debug(
                          "[cdp-relay] control plane request rejected, path={}, status={}",
                          path,
                          status);
                    }
                    throw remoteException(status, message);
                  })
              .requiredBody(responseType);
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] control plane request succeeded, path={}, elapsedMs={}",
            path,
            elapsedMillis(startedNanos));
      }
      return response;
    } catch (ResourceAccessException e) {
      throw requestUnavailable(path, startedNanos, e);
    }
  }

  private static ServiceUnavailableException requestUnavailable(
      String path, long startedNanos, ResourceAccessException cause) {
    if (log.isDebugEnabled()) {
      log.debug(
          "[cdp-relay] control plane request failed, path={}, elapsedMs={}",
          path,
          elapsedMillis(startedNanos),
          cause);
    }
    return new ServiceUnavailableException(
        KailashErrorCode.SERVICE_UNAVAILABLE, "control plane request failed: " + path, cause);
  }

  private static long elapsedMillis(long startedNanos) {
    return (System.nanoTime() - startedNanos) / 1_000_000;
  }

  private static BaseException remoteException(int status, String message) {
    return RemoteErrors.toException(status, null, message);
  }
}
