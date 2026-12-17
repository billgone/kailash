/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

public class CamelliaAdminClient implements AutoCloseable {

  public static final String API_KEY_HEADER = "X-Admin-API-Key";

  private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(30);

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final TypeReference<List<RouteSummary>> ROUTE_SUMMARIES = new TypeReference<>() {};

  private final HttpClient http;
  private final String baseUrl;
  private final String apiKey;
  private final Duration requestTimeout;

  public CamelliaAdminClient(String baseUrl, String apiKey) {
    this(baseUrl, apiKey, DEFAULT_REQUEST_TIMEOUT);
  }

  public CamelliaAdminClient(String baseUrl, String apiKey, Duration requestTimeout) {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "camellia admin baseUrl must not be blank");
    }
    if (apiKey == null || apiKey.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "camellia admin apiKey must not be blank");
    }
    if (requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "camellia admin requestTimeout must be positive");
    }
    String normalized = baseUrl.strip();
    this.baseUrl =
        normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
    this.apiKey = apiKey;
    this.requestTimeout = requestTimeout;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
  }

  public void putRoute(String slotId, RoutePut route) {
    requireSlotId(slotId);
    if (route == null) {
      throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "route must not be null");
    }
    exchange("PUT", "/admin/routes/" + slotId, MAPPER.writeValueAsBytes(route));
  }

  public void deleteRoute(String slotId) {
    requireSlotId(slotId);
    exchange("DELETE", "/admin/routes/" + slotId, null);
  }

  public List<RouteSummary> getRoutes() {
    String body = exchange("GET", "/admin/routes", null);
    try {
      return MAPPER.readValue(body, ROUTE_SUMMARIES);
    } catch (JacksonException e) {

      throw new CamelliaAdminException(
          200, "GET /admin/routes -> 200 but body is not a parseable route list: " + body, e);
    }
  }

  public void validate(String slotId, String probeKey, String expectedValue) {
    requireSlotId(slotId);
    if (probeKey == null || probeKey.isEmpty()) {
      throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "probeKey must not be empty");
    }
    if (expectedValue == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "expectedValue must not be null (empty string is allowed)");
    }
    byte[] body = MAPPER.writeValueAsBytes(new ValidateBody(probeKey, expectedValue));
    exchange("POST", "/admin/routes/" + slotId + "/validate", body);
  }

  @Override
  public void close() {
    http.close();
  }

  private record ValidateBody(String probeKey, String expectedValue) {}

  private static void requireSlotId(String slotId) {
    if (slotId == null || slotId.isEmpty()) {
      throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "slotId must not be empty");
    }
  }

  private String exchange(String method, String path, byte[] jsonBody) {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(requestTimeout)
            .header(API_KEY_HEADER, apiKey)
            .header("Accept", "application/json");
    if (jsonBody != null) {
      builder =
          builder
              .header("Content-Type", "application/json")
              .method(method, HttpRequest.BodyPublishers.ofByteArray(jsonBody));
    } else {
      builder = builder.method(method, HttpRequest.BodyPublishers.noBody());
    }
    HttpResponse<byte[]> response;
    try {
      response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException e) {

      throw new CamelliaAdminBackendException(
          "camellia admin api unreachable: " + method + " " + path, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CamelliaAdminBackendException(
          "interrupted calling camellia admin api: " + method + " " + path, e);
    }
    int status = response.statusCode();
    String bodyText = new String(response.body(), StandardCharsets.UTF_8);
    if (status >= 200 && status < 300) {
      return bodyText;
    }
    String summary = method + " " + path + " -> " + status + ": " + bodyText;
    if (status == 401) {
      throw new CamelliaAdminAuthException(summary);
    }
    if (status == 502) {
      throw new CamelliaAdminBackendException(summary);
    }
    throw new CamelliaAdminException(status, summary);
  }
}
