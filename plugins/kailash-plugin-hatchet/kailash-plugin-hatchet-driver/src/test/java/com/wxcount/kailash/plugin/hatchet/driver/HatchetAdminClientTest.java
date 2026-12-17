/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.apache.hc.core5.http.message.BasicHeader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HatchetAdminClientTest {

  private static final String BASE = "http://hatchet:8888";
  private static final String ADMIN_EMAIL = "admin@example.com";
  private static final String ADMIN_PASSWORD = "Admin123!!secret";
  private static final String SESSION_JWT = "session.jwt.cookie-value";

  private static final String MINTED_TOKEN_ID = "tok-uuid-1";

  private static String mintedJwt(String tokenId) {
    String payload =
        java.util.Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                ("{\"token_id\":\"" + tokenId + "\"}").getBytes(StandardCharsets.UTF_8));
    return "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCJ9." + payload + ".c2ln";
  }

  private CloseableHttpClient http;
  private HatchetAdminClient client;
  private ListAppender<ILoggingEvent> logEvents;
  private Logger clientLogger;
  private Logger sessionLogger;

  @BeforeEach
  void setUp() {
    http = mock(CloseableHttpClient.class);

    client =
        new HatchetAdminClient(BASE, new SlotCredentials(ADMIN_EMAIL, ADMIN_PASSWORD, null), http);

    clientLogger = (Logger) LoggerFactory.getLogger(HatchetAdminClient.class);
    sessionLogger = (Logger) LoggerFactory.getLogger(HatchetAdminSession.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    clientLogger.addAppender(logEvents);
    sessionLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    clientLogger.detachAppender(logEvents);
    sessionLogger.detachAppender(logEvents);
  }

  private static ClassicHttpResponse response(int status, String body) {
    BasicClassicHttpResponse r = new BasicClassicHttpResponse(status);
    r.setEntity(new StringEntity(body, StandardCharsets.UTF_8));
    return r;
  }

  private static ClassicHttpResponse loginOkResponse() {
    BasicClassicHttpResponse r = new BasicClassicHttpResponse(200);
    r.addHeader(new BasicHeader("Set-Cookie", "hatchet=" + SESSION_JWT + "; Path=/; HttpOnly"));
    r.setEntity(new StringEntity("{\"metadata\":{\"id\":\"user-1\"}}", StandardCharsets.UTF_8));
    return r;
  }

  private static ClassicHttpResponse loginOkResponse(String jwt) {
    BasicClassicHttpResponse r = new BasicClassicHttpResponse(200);
    r.addHeader(new BasicHeader("Set-Cookie", "hatchet=" + jwt + "; Path=/; HttpOnly"));
    r.setEntity(new StringEntity("{\"metadata\":{\"id\":\"user-1\"}}", StandardCharsets.UTF_8));
    return r;
  }

  private static ClassicHttpResponse logoutOkResponse() {
    return response(200, "{\"metadata\":{\"id\":\"user-1\"}}");
  }

  @SafeVarargs
  private final void stubSequence(ResponseStub... stubs) throws IOException {
    List<ResponseStub> queue = new ArrayList<>(List.of(stubs));
    when(http.execute(any(ClassicHttpRequest.class), any(HttpClientResponseHandler.class)))
        .thenAnswer(
            inv -> {
              ClassicHttpRequest req = inv.getArgument(0);
              HttpClientResponseHandler<Object> handler = inv.getArgument(1);
              assertThat(queue)
                  .as("unexpected request: %s %s", req.getMethod(), req.getPath())
                  .isNotEmpty();
              ResponseStub stub = queue.remove(0);
              assertThat(req.getPath()).endsWith(stub.pathSuffix());
              if (stub.failure() != null) {
                throw stub.failure();
              }
              return handler.handleResponse(stub.response());
            });
  }

  private record ResponseStub(String pathSuffix, ClassicHttpResponse response, Exception failure) {

    ResponseStub(String pathSuffix, ClassicHttpResponse response) {
      this(pathSuffix, response, null);
    }

    static ResponseStub failure(String pathSuffix, Exception failure) {
      return new ResponseStub(pathSuffix, null, failure);
    }
  }

  private void openAndCloseSession() {
    client.openSession().close();
  }

  private List<ILoggingEvent> logoutLogEvents() {
    return logEvents.list.stream().filter(e -> e.getFormattedMessage().contains("logout")).toList();
  }

  private static String cookieHeader(ClassicHttpRequest r) {
    try {
      return r.getHeader("Cookie") == null ? null : r.getHeader("Cookie").getValue();
    } catch (Exception e) {
      return null;
    }
  }

  @Test
  void openSessionThenCreateTenant_carriesCookie() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-1\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    String id;
    try (HatchetAdminSession session = client.openSession()) {
      id = session.createTenant("kailash-slot-abc", "n");
    }

    assertThat(id).isEqualTo("uuid-1");

    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().endsWith("/api/v1/tenants")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + SESSION_JWT)),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void businessCall401_reLoginOnce_retrySucceeds() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", response(401, "{\"errors\":[\"unauthorized\"]}")),
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-2\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    String id;
    try (HatchetAdminSession session = client.openSession()) {
      id = session.createTenant("kailash-slot-abc", "n");
    }

    assertThat(id).isEqualTo("uuid-2");

    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void still401AfterReLogin_throwsHatchetManagementException() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", response(401, "{}")),
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", response(401, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThatThrownBy(() -> session.createTenant("kailash-slot-abc", "n"))
          .isInstanceOf(HatchetManagementException.class);
    }

    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/tenants")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void loginFails403_failFastNoFallback() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", response(403, "{\"errors\":[\"forbidden\"]}")));

    assertThatThrownBy(client::openSession).isInstanceOf(HatchetManagementException.class);

    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void createTenant_slugConflict_throwsTenantSlugConflictException() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants",
            response(400, "{\"errors\":[\"Tenant with that slug already exists\"]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThatThrownBy(() -> session.createTenant("kailash-slot-abc", "n"))
          .isInstanceOf(TenantSlugConflictException.class);
    }
  }

  @Test
  void revokeToken_404_idempotentlySwallowedWithInfoLog() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/api-tokens/token-1", response(404, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    client.revokeToken("token-1");

    assertThat(
            logEvents.list.stream()
                .filter(e -> e.getLevel() == Level.INFO)
                .anyMatch(e -> e.getFormattedMessage().contains("token-1")))
        .as("revoke 404 should leave an info log (with tokenId)")
        .isTrue();
  }

  @Test
  void deleteTenant_204_softDeletesViaEngineApi() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants/tenant-1", response(204, "")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    client.deleteTenant("tenant-1");

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "DELETE".equals(r.getMethod())
                        && r.getPath().endsWith("/api/v1/tenants/tenant-1")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void deleteTenant_404_idempotentlySwallowedWithInfoLog() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants/tenant-1", response(404, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    client.deleteTenant("tenant-1");

    assertThat(
            logEvents.list.stream()
                .filter(e -> e.getLevel() == Level.INFO)
                .anyMatch(e -> e.getFormattedMessage().contains("tenant-1")))
        .as("delete 404 should leave an info log (with tenantId)")
        .isTrue();
  }

  @Test
  void deleteTenant_403_propagatesNotSwallowed() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/tenant-1", response(403, "{\"message\":\"only owners may delete\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    assertThatThrownBy(() -> client.deleteTenant("tenant-1"))
        .isInstanceOf(HatchetManagementException.class);
  }

  @Test
  void getTenant404_findTenantReturnsEmpty() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/no-such-id", response(404, "{\"errors\":[\"not found\"]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThat(session.findTenant("no-such-id")).isEmpty();
    }
  }

  @Test
  void findTenantBySlug_hitMembershipsFilteredBySlug() throws Exception {

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/users/memberships",
            response(
                200,
                "{\"rows\":["
                    + "{\"metadata\":{\"id\":\"m-1\"},\"user\":{},\"role\":\"OWNER\","
                    + "\"tenant\":{\"metadata\":{\"id\":\"uuid-other\"},\"slug\":\"other-tenant\",\"name\":\"x\"}},"
                    + "{\"metadata\":{\"id\":\"m-2\"},\"user\":{},\"role\":\"OWNER\","
                    + "\"tenant\":{\"metadata\":{\"id\":\"uuid-hit\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}}"
                    + "]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThat(session.findTenantBySlug("kailash-slot-abc"))
          .hasValueSatisfying(
              t -> {
                assertThat(t.id()).isEqualTo("uuid-hit");
                assertThat(t.slug()).isEqualTo("kailash-slot-abc");
                assertThat(t.name()).isEqualTo("n");
              });
    }
  }

  @Test
  void findTenantBySlug_largeBodyOver64kb_notTruncated() throws Exception {

    StringBuilder rows = new StringBuilder();
    String filler = "f".repeat(600);
    for (int i = 0; i < 130; i++) {
      if (i > 0) {
        rows.append(',');
      }
      rows.append("{\"metadata\":{\"id\":\"m-")
          .append(i)
          .append("\"},\"user\":{},\"role\":\"OWNER\",\"tenant\":{\"metadata\":{\"id\":\"uuid-")
          .append(i)
          .append("\"},\"slug\":\"filler-tenant-")
          .append(i)
          .append("\",\"name\":\"")
          .append(filler)
          .append("\"}}");
    }
    rows.append(",{\"metadata\":{\"id\":\"m-hit\"},\"user\":{},\"role\":\"OWNER\",")
        .append(
            "\"tenant\":{\"metadata\":{\"id\":\"uuid-hit\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}}");
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/memberships", response(200, "{\"rows\":[" + rows + "]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThat(session.findTenantBySlug("kailash-slot-abc"))
          .hasValueSatisfying(t -> assertThat(t.id()).isEqualTo("uuid-hit"));
    }
  }

  @Test
  void findTenantBySlug_missReturnsEmpty() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/users/memberships",
            response(
                200,
                "{\"rows\":["
                    + "{\"metadata\":{\"id\":\"m-1\"},\"user\":{},\"role\":\"OWNER\","
                    + "\"tenant\":{\"metadata\":{\"id\":\"uuid-other\"},\"slug\":\"other-tenant\",\"name\":\"x\"}}"
                    + "]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThat(session.findTenantBySlug("kailash-slot-abc")).isEmpty();
    }
  }

  @Test
  void passwordAndToken_neverLogged() throws Exception {

    String minted = mintedJwt(MINTED_TOKEN_ID);
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-1\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()),
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/uuid-1/api-tokens", response(200, "{\"token\":\"" + minted + "\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      session.createTenant("kailash-slot-abc", "n");
    }
    HatchetAdminClient.MintedToken out = client.mintToken("uuid-1", "kailash-slot-abc");
    assertThat(out.token()).isEqualTo(minted);
    assertThat(out.tokenId()).isEqualTo(MINTED_TOKEN_ID);

    for (ILoggingEvent e : logEvents.list) {
      String msg = e.getFormattedMessage();
      assertThat(msg).doesNotContain(ADMIN_PASSWORD);
      assertThat(msg).doesNotContain(SESSION_JWT);
      assertThat(msg).doesNotContain(minted);
    }
  }

  @Test
  void mintToken_extractsTokenIdFromJwtPayloadClaim() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/uuid-1/api-tokens",
            response(200, "{\"token\":\"" + mintedJwt("tok-claim-1") + "\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    HatchetAdminClient.MintedToken out = client.mintToken("uuid-1", "kailash-slot-abc");

    assertThat(out.tokenId()).isEqualTo("tok-claim-1");
  }

  @Test
  void mintToken_missingTokenIdClaim_failsFast() throws Exception {
    String noClaimJwt =
        "eyJhbGciOiJFUzI1NiJ9."
            + java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString("{\"sub\":\"uuid-1\"}".getBytes(StandardCharsets.UTF_8))
            + ".c2ln";
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/uuid-1/api-tokens",
            response(200, "{\"token\":\"" + noClaimJwt + "\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    assertThatThrownBy(() -> client.mintToken("uuid-1", "kailash-slot-abc"))
        .isInstanceOf(HatchetManagementException.class)
        .hasMessageContaining("token_id");
  }

  @Test
  void mintToken_malformedJwt_failsFast() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/uuid-1/api-tokens", response(200, "{\"token\":\"not-a-jwt\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    assertThatThrownBy(() -> client.mintToken("uuid-1", "kailash-slot-abc"))
        .isInstanceOf(HatchetManagementException.class)
        .hasMessageContaining("JWT");
  }

  @Test
  void mintToken_unreadablePayload_failsFast() throws Exception {
    String notBase64 = "eyJhbGciOiJFUzI1NiJ9.b!!!.c2ln";
    String notJson =
        "eyJhbGciOiJFUzI1NiJ9."
            + java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString("not-json".getBytes(StandardCharsets.UTF_8))
            + ".c2ln";

    for (String badToken : new String[] {notBase64, notJson}) {
      stubSequence(
          new ResponseStub("/api/v1/users/login", loginOkResponse()),
          new ResponseStub(
              "/api/v1/tenants/uuid-1/api-tokens",
              response(200, "{\"token\":\"" + badToken + "\"}")),
          new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

      assertThatThrownBy(() -> client.mintToken("uuid-1", "kailash-slot-abc"))
          .as("token=%s", badToken)
          .isInstanceOf(HatchetManagementException.class)
          .hasMessageContaining("payload");
    }
  }

  @Test
  void revokeToken_non404Error_rethrown() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/api-tokens/token-1", response(500, "{\"x\":1}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    assertThatThrownBy(() -> client.revokeToken("token-1"))
        .isInstanceOf(HatchetManagementException.class);
  }

  @Test
  void twoOpenSessions_eachLoginsOnceWithOwnCookie() throws Exception {

    String firstJwt = "session.first.jwt";
    String secondJwt = "session.second.jwt";
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse(firstJwt)),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-1\"},\"slug\":\"kailash-slot-a\",\"name\":\"a\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()),
        new ResponseStub("/api/v1/users/login", loginOkResponse(secondJwt)),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-2\"},\"slug\":\"kailash-slot-b\",\"name\":\"b\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession s1 = client.openSession()) {
      assertThat(s1.createTenant("kailash-slot-a", "a")).isEqualTo("uuid-1");
      assertThat(s1.currentCookie()).isEqualTo(firstJwt);
    }

    try (HatchetAdminSession s2 = client.openSession()) {
      assertThat(s2.createTenant("kailash-slot-b", "b")).isEqualTo("uuid-2");
      assertThat(s2.currentCookie()).isEqualTo(secondJwt);
    }

    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().endsWith("/api/v1/tenants")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + firstJwt)),
            any(HttpClientResponseHandler.class));
    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().endsWith("/api/v1/tenants")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + secondJwt)),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void concurrentTwoSessions_eachHoldsOwnCookieNoOverwrite() throws Exception {
    String jwtA = "session.concurrent.a";
    String jwtB = "session.concurrent.b";

    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse(jwtA)),
        new ResponseStub("/api/v1/users/login", loginOkResponse(jwtB)),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-a\"},\"slug\":\"kailash-slot-a\",\"name\":\"a\"}")),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-b\"},\"slug\":\"kailash-slot-b\",\"name\":\"b\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession sA = client.openSession();
        HatchetAdminSession sB = client.openSession()) {

      assertThat(sA.currentCookie()).isEqualTo(jwtA);
      assertThat(sB.currentCookie()).isEqualTo(jwtB);
      assertThat(sA.currentCookie()).isNotEqualTo(sB.currentCookie());

      assertThat(sA.createTenant("kailash-slot-a", "a")).isEqualTo("uuid-a");
      assertThat(sB.createTenant("kailash-slot-b", "b")).isEqualTo("uuid-b");

      assertThat(sA.currentCookie()).isEqualTo(jwtA);
      assertThat(sB.currentCookie()).isEqualTo(jwtB);
    }

    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().endsWith("/api/v1/tenants")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + jwtA)),
            any(HttpClientResponseHandler.class));
    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().endsWith("/api/v1/tenants")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + jwtB)),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void deleteRateLimit_successPathIssuesDeleteWithSessionCookie() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants/uuid-1/rate-limits?key=k", response(200, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      session.deleteRateLimit("uuid-1", "k");
    }

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "DELETE".equals(r.getMethod())
                        && r.getPath().endsWith("/api/v1/tenants/uuid-1/rate-limits?key=k")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + SESSION_JWT)),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void loginMissingSetCookie_failFast() throws Exception {
    stubSequence(new ResponseStub("/api/v1/users/login", response(200, "{}")));

    assertThatThrownBy(client::openSession).isInstanceOf(HatchetManagementException.class);
  }

  @Test
  void findTenant_non404ManagementFailure_rethrows() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants/t-1", response(500, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThatThrownBy(() -> session.findTenant("t-1"))
          .isInstanceOf(HatchetManagementException.class);
    }
  }

  private static HttpEntity unreadableEntity() throws Exception {
    HttpEntity entity = mock(HttpEntity.class);
    when(entity.getContent()).thenThrow(new IOException("connection reset by peer"));
    return entity;
  }

  @Test
  void loginIoFailure_throwsManagementException() throws Exception {
    when(http.execute(any(ClassicHttpRequest.class), any(HttpClientResponseHandler.class)))
        .thenThrow(new IOException("connection refused"));

    assertThatThrownBy(client::openSession)
        .isInstanceOfSatisfying(
            HatchetManagementException.class,
            e -> {
              assertThat(e.getMessage()).contains("login IO failed");
              assertThat(e.getCause()).isInstanceOf(IOException.class);
            });
  }

  @Test
  void login500_failFastNoRetry() throws Exception {
    stubSequence(new ResponseStub("/api/v1/users/login", response(500, "{\"errors\":[\"boom\"]}")));

    assertThatThrownBy(client::openSession)
        .isInstanceOfSatisfying(
            HatchetManagementException.class,
            e -> assertThat(e.getMessage()).contains("login failed").contains("status=500"));
    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void businessCallIoFailure_throwsManagementException() throws Exception {
    java.util.concurrent.atomic.AtomicBoolean loggedIn =
        new java.util.concurrent.atomic.AtomicBoolean();
    when(http.execute(any(ClassicHttpRequest.class), any(HttpClientResponseHandler.class)))
        .thenAnswer(
            inv -> {
              ClassicHttpRequest req = inv.getArgument(0);
              HttpClientResponseHandler<Object> handler = inv.getArgument(1);
              if (!loggedIn.get()) {
                assertThat(req.getPath()).endsWith("/api/v1/users/login");
                loggedIn.set(true);
                return handler.handleResponse(loginOkResponse());
              }
              throw new IOException("connection reset by peer");
            });

    try (HatchetAdminSession session = client.openSession()) {
      assertThatThrownBy(() -> session.createTenant("kailash-slot-abc", "n"))
          .isInstanceOfSatisfying(
              HatchetManagementException.class,
              e -> {
                assertThat(e.getMessage()).contains("call IO failed");
                assertThat(e.getCause()).isInstanceOf(IOException.class);
              });
    }
  }

  @Test
  void slugConflictUnreadableBody_treatedAsGeneric400WithWarn() throws Exception {
    BasicClassicHttpResponse conflict = new BasicClassicHttpResponse(400);
    conflict.setEntity(unreadableEntity());
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", conflict),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {

      assertThatThrownBy(() -> session.createTenant("kailash-slot-abc", "n"))
          .isInstanceOf(HatchetManagementException.class)
          .isNotInstanceOf(TenantSlugConflictException.class);
    }
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("slug conflict detection failed");
            });
  }

  @Test
  void businessCallUnreadableBody_throwsManagementException() throws Exception {
    BasicClassicHttpResponse unreadable = new BasicClassicHttpResponse(200);
    unreadable.setEntity(unreadableEntity());
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", unreadable),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      assertThatThrownBy(() -> session.createTenant("kailash-slot-abc", "n"))
          .isInstanceOfSatisfying(
              HatchetManagementException.class,
              e -> {
                assertThat(e.getMessage()).contains("failed to read response body");
                assertThat(e.getCause()).isInstanceOf(IOException.class);
              });
    }
  }

  @Test
  void revokeTokenNoEntityBody_blankBodyHandledGracefully() throws Exception {
    BasicClassicHttpResponse noContent = new BasicClassicHttpResponse(204);
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/api-tokens/tok-1", noContent),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    client.revokeToken("tok-1");

    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage()).contains("revoke token ok");
            });
  }

  @Test
  void listTokens_parsesRowsIntoTokenInfos() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/t-1/api-tokens",
            response(
                200,
                "{\"rows\":[{\"metadata\":{\"id\":\"tok-1\"},\"name\":\"kailash-slot-a\"},"
                    + "{\"metadata\":{\"id\":\"tok-2\"},\"name\":\"kailash-slot-b\"}]}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    List<HatchetAdminClient.TokenInfo> tokens = client.listTokens("t-1");

    assertThat(tokens).hasSize(2);
    assertThat(tokens.get(0).id()).isEqualTo("tok-1");
    assertThat(tokens.get(0).name()).isEqualTo("kailash-slot-a");
    assertThat(tokens.get(1).id()).isEqualTo("tok-2");
  }

  @Test
  void probeEndpoints_issueGetWithSessionCookie() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub(
            "/api/v1/tenants/t-1",
            response(200, "{\"metadata\":{\"id\":\"t-1\"},\"slug\":\"s\",\"name\":\"n\"}")),
        new ResponseStub(
            "/api/v1/tenants/t-1/step-run-queue-metrics", response(200, "{\"queues\":{}}")),
        new ResponseStub("/api/v1/tenants/t-1/task-stats", response(200, "{\"totals\":{}}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      HatchetAdminClient.TenantInfo tenant = session.getTenant("t-1");
      assertThat(tenant.id()).isEqualTo("t-1");
      assertThat(session.queueMetrics("t-1").path("queues").isObject()).isTrue();
      assertThat(session.taskStats("t-1").has("totals")).isTrue();
    }
  }

  @Test
  void cancelInFlightRuns_issuesPostWithFilter() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/stable/tenants/t-1/tasks/cancel", response(200, "{}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      session.cancelInFlightRuns("t-1");
    }

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "POST".equals(r.getMethod())
                        && r.getPath().endsWith("/api/v1/stable/tenants/t-1/tasks/cancel")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void close_postsLogoutWithSessionCookie() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    openAndCloseSession();

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "POST".equals(r.getMethod())
                        && r.getPath().equals("/api/v1/users/logout")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + SESSION_JWT)),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void close_afterReLogin_logsOutWithReLoginCookie() throws Exception {
    String reloginJwt = "session.relogin.jwt";
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", response(401, "{\"errors\":[\"unauthorized\"]}")),
        new ResponseStub("/api/v1/users/login", loginOkResponse(reloginJwt)),
        new ResponseStub(
            "/api/v1/tenants",
            response(
                200,
                "{\"metadata\":{\"id\":\"uuid-1\"},\"slug\":\"kailash-slot-abc\",\"name\":\"n\"}")),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = client.openSession()) {
      session.createTenant("kailash-slot-abc", "n");
    }

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "POST".equals(r.getMethod()) && r.getPath().equals("/api/v1/users/logout")),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    r.getPath().equals("/api/v1/users/logout")
                        && cookieHeader(r) != null
                        && cookieHeader(r).contains("hatchet=" + reloginJwt)),
            any(HttpClientResponseHandler.class));

    verify(http, times(2))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }

  private static Stream<Exception> logoutFailures() {
    return Stream.of(
        new IOException("connection reset by peer"),
        new IllegalStateException("Connection pool shut down"));
  }

  @ParameterizedTest
  @MethodSource("logoutFailures")
  void close_logoutThrows_swallowedWithWarnLog(Exception failure) throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        ResponseStub.failure("/api/v1/users/logout", failure));

    assertThatCode(this::openAndCloseSession).doesNotThrowAnyException();

    assertThat(logoutLogEvents())
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);

              assertThat(event.getThrowableProxy()).isNotNull();
              assertThat(event.getThrowableProxy().getMessage()).isEqualTo(failure.getMessage());
            });
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403})
  void close_logoutSessionAlreadyInvalid_loggedInfoWithoutReLogin(int status) throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/logout", response(status, "{\"errors\":[\"forbidden\"]}")));

    assertThatCode(this::openAndCloseSession).doesNotThrowAnyException();

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "POST".equals(r.getMethod())
                        && r.getPath().equals("/api/v1/users/logout")
                        && cookieHeader(r) != null),
            any(HttpClientResponseHandler.class));

    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().endsWith("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));

    assertThat(logoutLogEvents())
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage()).contains("status=" + status);
            });
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 500})
  void close_logoutRejected_swallowedWithWarnLog(int status) throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/logout", response(status, "{\"errors\":[\"boom\"]}")));

    assertThatCode(this::openAndCloseSession).doesNotThrowAnyException();

    assertThat(logoutLogEvents())
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("status=" + status);
            });
  }

  @Test
  void logoutLogs_neverContainCookie() throws Exception {
    String jwt = "session.logout.secret-cookie-value";
    for (ResponseStub logoutStub :
        new ResponseStub[] {
          new ResponseStub("/api/v1/users/logout", logoutOkResponse()),
          new ResponseStub("/api/v1/users/logout", response(403, "{}")),
          new ResponseStub("/api/v1/users/logout", response(500, "{}")),
          ResponseStub.failure("/api/v1/users/logout", new IOException("connection reset"))
        }) {
      logEvents.list.clear();
      stubSequence(new ResponseStub("/api/v1/users/login", loginOkResponse(jwt)), logoutStub);

      openAndCloseSession();

      assertThat(logoutLogEvents()).as("logout stub=%s", logoutStub).isNotEmpty();
      for (ILoggingEvent e : logEvents.list) {
        String text =
            e.getFormattedMessage()
                + (e.getThrowableProxy() == null ? "" : e.getThrowableProxy().getMessage());
        assertThat(text).doesNotContain(jwt);
      }
    }
  }

  @Test
  void closeTwice_isSafe_logsOutOnce() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    HatchetAdminSession session = client.openSession();
    session.close();
    assertThatCode(session::close).doesNotThrowAnyException();

    verify(http, times(1))
        .execute(
            argThat(
                (ClassicHttpRequest r) ->
                    "POST".equals(r.getMethod()) && r.getPath().equals("/api/v1/users/logout")),
            any(HttpClientResponseHandler.class));
  }

  @Test
  void businessCallThrows_logoutFailureNotAddedAsSuppressed() throws Exception {
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/tenants", response(500, "{}")),
        ResponseStub.failure("/api/v1/users/logout", new IOException("connection reset")));

    assertThatThrownBy(
            () -> {
              try (HatchetAdminSession session = client.openSession()) {
                session.createTenant("kailash-slot-abc", "n");
              }
            })
        .isInstanceOfSatisfying(
            HatchetManagementException.class,
            e -> {

              assertThat(e.getMessage()).contains("status=500");
              assertThat(e.getSuppressed()).isEmpty();
            });

    assertThat(logoutLogEvents())
        .singleElement()
        .satisfies(event -> assertThat(event.getLevel()).isEqualTo(Level.WARN));
  }

  @Test
  void close_closesUnderlyingHttpClient() throws Exception {
    client.close();
    verify(http).close();
  }

  @Test
  void trailingSlashBaseUrl_normalizedBeforeRequests() throws Exception {
    HatchetAdminClient slashed =
        new HatchetAdminClient(
            "http://hatchet:8888/", new SlotCredentials(ADMIN_EMAIL, ADMIN_PASSWORD, null), http);
    stubSequence(
        new ResponseStub("/api/v1/users/login", loginOkResponse()),
        new ResponseStub("/api/v1/users/logout", logoutOkResponse()));

    try (HatchetAdminSession session = slashed.openSession()) {
      assertThat(session.currentCookie()).isEqualTo(SESSION_JWT);
    }
    verify(http, times(1))
        .execute(
            argThat((ClassicHttpRequest r) -> r.getPath().equals("/api/v1/users/login")),
            any(HttpClientResponseHandler.class));
  }
}
