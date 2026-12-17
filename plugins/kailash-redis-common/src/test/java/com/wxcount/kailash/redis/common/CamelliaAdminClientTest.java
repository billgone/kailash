/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import com.wxcount.common.exception.InternalErrorException;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class CamelliaAdminClientTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String API_KEY = "test-admin-key";

  private MockWebServer server;
  private CamelliaAdminClient client;

  @BeforeEach
  void setUp() throws Exception {
    server = new MockWebServer();
    server.start();

    client = new CamelliaAdminClient(server.url("/").toString(), API_KEY);
  }

  @AfterEach
  void tearDown() throws Exception {
    server.shutdown();
  }

  @Test
  void putRoute_ok_sendsApiKeyHeaderAndRouteJsonBody() throws Exception {
    server.enqueue(
        new MockResponse().setResponseCode(200).setBody("{\"slotId\":\"s-1\",\"loaded\":true}"));

    client.putRoute(
        "s-1",
        new RoutePut(
            "redis://10.1.2.3:6379",
            3,
            "slot-s-1",
            "slot-pass",
            "kailash-db-mover",
            "helper-pass"));

    RecordedRequest request = server.takeRequest();
    assertThat(request.getMethod()).isEqualTo("PUT");
    assertThat(request.getPath()).isEqualTo("/admin/routes/s-1");
    assertThat(request.getHeader("X-Admin-API-Key")).isEqualTo(API_KEY);
    assertThat(request.getHeader("Content-Type")).contains("application/json");
    JsonNode body = MAPPER.readTree(request.getBody().readUtf8());
    assertThat(body.get("backendUrl").asString()).isEqualTo("redis://10.1.2.3:6379");
    assertThat(body.get("db").isInt()).isTrue();
    assertThat(body.get("db").intValue()).isEqualTo(3);
    assertThat(body.get("slotUser").asString()).isEqualTo("slot-s-1");
    assertThat(body.get("slotPassword").asString()).isEqualTo("slot-pass");
    assertThat(body.get("helperUser").asString()).isEqualTo("kailash-db-mover");
    assertThat(body.get("helperPassword").asString()).isEqualTo("helper-pass");
  }

  @Test
  void putRoute_nullHelpers_serializedAsJsonNull() throws Exception {
    server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));

    client.putRoute(
        "s-2", new RoutePut("redis://10.1.2.3:6379", 0, "slot-s-2", "slot-pass", null, null));

    RecordedRequest request = server.takeRequest();
    JsonNode body = MAPPER.readTree(request.getBody().readUtf8());
    assertThat(body.path("helperUser").isNull()).isTrue();
    assertThat(body.path("helperPassword").isNull()).isTrue();
    assertThat(body.get("slotUser").asString()).isEqualTo("slot-s-2");
  }

  @Test
  void putRoute_401_authException() {
    server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":\"unauthorized\"}"));

    assertThatThrownBy(
            () ->
                client.putRoute("s-3", new RoutePut("redis://h:1", 0, "slot-s-3", "p", null, null)))
        .isInstanceOf(CamelliaAdminAuthException.class)
        .isInstanceOf(CamelliaAdminException.class)
        .hasMessageContaining("PUT /admin/routes/s-3 -> 401")
        .hasMessageContaining("unauthorized");
  }

  @Test
  void putRoute_502_backendExceptionWithServerReason() {
    server.enqueue(
        new MockResponse()
            .setResponseCode(502)
            .setBody("{\"error\":\"backend connect/auth fail\"}"));

    assertThatThrownBy(
            () ->
                client.putRoute("s-4", new RoutePut("redis://h:1", 0, "slot-s-4", "p", null, null)))
        .isInstanceOf(CamelliaAdminBackendException.class)
        .hasMessageContaining("backend connect/auth fail");
  }

  @Test
  void putRoute_409_genericExceptionCarriesStatus() {
    server.enqueue(
        new MockResponse()
            .setResponseCode(409)
            .setBody("{\"error\":\"invalid route: db 必填且不小于 0\"}"));

    CamelliaAdminException e =
        catchThrowableOfType(
            CamelliaAdminException.class,
            () ->
                client.putRoute(
                    "s-5", new RoutePut("redis://h:1", 0, "slot-s-5", "p", null, null)));
    assertThat(e).isNotInstanceOf(CamelliaAdminAuthException.class);
    assertThat(e).isNotInstanceOf(CamelliaAdminBackendException.class);
    assertThat(e.httpStatus()).isEqualTo(409);
    assertThat(e.getMessage()).contains("db 必填且不小于 0");
  }

  @Test
  void deleteRoute_ok_sendsDeleteWithApiKey() throws Exception {
    server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"deleted\":\"s-1\"}"));

    client.deleteRoute("s-1");

    RecordedRequest request = server.takeRequest();
    assertThat(request.getMethod()).isEqualTo("DELETE");
    assertThat(request.getPath()).isEqualTo("/admin/routes/s-1");
    assertThat(request.getHeader("X-Admin-API-Key")).isEqualTo(API_KEY);
  }

  @Test
  void getRoutes_ok_parsesSummaries() throws Exception {
    server.enqueue(
        new MockResponse()
            .setResponseCode(200)
            .setBody(
                "[{\"slotId\":\"s-1\",\"db\":3,\"loaded\":true},"
                    + "{\"slotId\":\"s-2\",\"db\":0,\"loaded\":false}]"));

    List<RouteSummary> routes = client.getRoutes();

    assertThat(routes)
        .containsExactly(new RouteSummary("s-1", 3, true), new RouteSummary("s-2", 0, false));
    RecordedRequest request = server.takeRequest();
    assertThat(request.getMethod()).isEqualTo("GET");
    assertThat(request.getPath()).isEqualTo("/admin/routes");
    assertThat(request.getHeader("X-Admin-API-Key")).isEqualTo(API_KEY);
  }

  @Test
  void validate_ok_sendsProbeBody() throws Exception {
    server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"match\":true}"));

    client.validate("s-1", "kailash:probe:1", "expected-42");

    RecordedRequest request = server.takeRequest();
    assertThat(request.getMethod()).isEqualTo("POST");
    assertThat(request.getPath()).isEqualTo("/admin/routes/s-1/validate");
    assertThat(request.getHeader("X-Admin-API-Key")).isEqualTo(API_KEY);
    JsonNode body = MAPPER.readTree(request.getBody().readUtf8());
    assertThat(body.get("probeKey").asString()).isEqualTo("kailash:probe:1");
    assertThat(body.get("expectedValue").asString()).isEqualTo("expected-42");
  }

  @Test
  void validate_502_backendException() {
    server.enqueue(
        new MockResponse().setResponseCode(502).setBody("{\"error\":\"probe value mismatch\"}"));

    assertThatThrownBy(() -> client.validate("s-1", "k", "v"))
        .isInstanceOf(CamelliaAdminBackendException.class)
        .hasMessageContaining("probe value mismatch");
  }

  @Test
  void getRoutes_malformedBody_wrappedAsGenericException() {
    server.enqueue(new MockResponse().setResponseCode(200).setBody("not-json"));

    CamelliaAdminException e =
        catchThrowableOfType(CamelliaAdminException.class, client::getRoutes);

    assertThat(e).isNotInstanceOf(CamelliaAdminAuthException.class);
    assertThat(e).isNotInstanceOf(CamelliaAdminBackendException.class);
    assertThat(e.httpStatus()).isEqualTo(200);
    assertThat(e).hasCauseInstanceOf(JacksonException.class);
    assertThat(e.getMessage()).contains("GET /admin/routes").contains("not-json");
  }

  @Test
  void unreachable_backendException() throws Exception {
    server.shutdown();

    assertThatThrownBy(client::getRoutes).isInstanceOf(CamelliaAdminBackendException.class);
  }

  @Test
  void constructor_blankArguments_failFast() {
    assertThatThrownBy(() -> new CamelliaAdminClient("", API_KEY))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> new CamelliaAdminClient("http://localhost:1", " "))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void constructor_nonPositiveRequestTimeout_failFast() {
    assertThatThrownBy(() -> new CamelliaAdminClient("http://localhost:1", API_KEY, null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("requestTimeout");
    assertThatThrownBy(
            () -> new CamelliaAdminClient("http://localhost:1", API_KEY, java.time.Duration.ZERO))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("requestTimeout");
    assertThatThrownBy(
            () ->
                new CamelliaAdminClient(
                    "http://localhost:1", API_KEY, java.time.Duration.ofSeconds(-1)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("requestTimeout");
  }

  @Test
  void putRoute_nullRoute_failFastBeforeAnyRequest() {
    assertThatThrownBy(() -> client.putRoute("s-null-route", null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("route must not be null");
    assertThat(server.getRequestCount()).isZero();
  }

  @Test
  void blankSlotId_failFastOnAllVerbs() {
    assertThatThrownBy(
            () -> client.putRoute("", new RoutePut("redis://h:1", 0, "u", "p", null, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("slotId must not be empty");
    assertThatThrownBy(() -> client.deleteRoute(""))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("slotId must not be empty");
    assertThatThrownBy(() -> client.validate("", "k", "v"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("slotId must not be empty");
    assertThat(server.getRequestCount()).isZero();
  }

  @Test
  void validate_blankProbeKeyOrNullExpectedValue_failFast() {
    assertThatThrownBy(() -> client.validate("s-v", "", "v"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("probeKey must not be empty");
    assertThatThrownBy(() -> client.validate("s-v", "kailash:probe:1", null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("expectedValue must not be null");
    assertThat(server.getRequestCount()).isZero();
  }

  @Test
  void routePut_toString_masksPasswords() {
    RoutePut route =
        new RoutePut(
            "redis://h:1", 3, "slot-s-1", "slot-secret-pw", "kailash-db-mover", "helper-secret-pw");

    String text = route.toString();

    assertThat(text).contains("***");
    assertThat(text).doesNotContain("slot-secret-pw").doesNotContain("helper-secret-pw");
    assertThat(text).contains("redis://h:1").contains("db=3").contains("slot-s-1");
  }

  @Test
  void close_isAutoCloseableAndIdempotent() throws Exception {
    server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
    try (CamelliaAdminClient closable =
        new CamelliaAdminClient(server.url("/").toString(), API_KEY)) {
      assertThat(closable.getRoutes()).isEmpty();
    }

    CamelliaAdminClient second = new CamelliaAdminClient("http://localhost:1", API_KEY);
    second.close();
    second.close();
  }
}
