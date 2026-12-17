/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.cdprelay.core.Json;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

import static com.wxcount.kailash.cdprelay.endpoint.TestObjectProviders.absent;
import static com.wxcount.kailash.cdprelay.endpoint.TestObjectProviders.fixed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CdpHandshakeInterceptorTest {

  private static final String SLOT_ID = "slot-1";
  private static final String CONTEXT_ID = "ctx-1";
  private static final RelayAuthorizer.SlotView SLOT_VIEW =
      new RelayAuthorizer.SlotView(
          SLOT_ID,
          "chrome",
          CONTEXT_ID,
          "chrome-1",
          "http://chrome-1:9222",
          Instant.now().plusSeconds(600));

  private RelayAuthorizer authorizer;
  private Function<String, CdpRelayHooks> hooksResolver;
  private CdpTargetCatalog targetCatalog;
  private CdpHandshakeInterceptor interceptor;
  private RelayManager connections;

  @BeforeEach
  void setUp() {
    AuthContext.set("7", "tester", UserRole.USER);
    authorizer = mock(RelayAuthorizer.class);
    when(authorizer.authorize(SLOT_ID)).thenReturn(SLOT_VIEW);
    hooksResolver = category -> new NoopHooks();
    targetCatalog = mock(CdpTargetCatalog.class);
    connections = new RelayManager(1);
    interceptor =
        new CdpHandshakeInterceptor(
            new RelaySeams(fixed(authorizer), fixed(hooksResolver)), targetCatalog, connections);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "① allowed: attributes injected complete (relay.slot/relay.hooks/relay.user,"
          + " page-level default targetId=null), status untouched")
  void allowed_injectsAttributes() {
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();
    Map<String, Object> attributes = new HashMap<>();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            attributes);

    assertThat(allowed).isTrue();
    assertThat(servletResponse.getStatus()).isEqualTo(200);
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_SLOT)).isEqualTo(SLOT_VIEW);
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_HOOKS)).isNotNull();
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_USER)).isEqualTo("tester");
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_TARGET_ID)).isNull();
  }

  @Test
  @DisplayName(
      "② seam denial: authorize throws ForbiddenException → false + 403 (BaseException"
          + " HTTP semantics passed through)")
  void deniedBySeam_mapsSeamHttpStatus() {
    doThrow(new ForbiddenException(AuthErrorCode.FORBIDDEN)).when(authorizer).authorize(SLOT_ID);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(403);
  }

  @Test
  @DisplayName("③ category without CDP capability: hooksResolver returns null → false + 501")
  void noHooks_notImplemented() {
    hooksResolver = category -> null;
    interceptor =
        new CdpHandshakeInterceptor(
            new RelaySeams(fixed(authorizer), fixed(hooksResolver)), targetCatalog, connections);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(501);
  }

  @Test
  @DisplayName(
      "④ page-level allowed: targetId belongs to this slot (transient getTargets compared"
          + " by contextId) → true + attributes carry targetId")
  void pageBridge_ownedTargetAllowed() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenReturn(List.of(targetInfo("T1", CONTEXT_ID)));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();
    Map<String, Object> attributes = new HashMap<>();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T1"),
            response(servletResponse),
            new TextWebSocketHandler(),
            attributes);

    assertThat(allowed).isTrue();
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_TARGET_ID)).isEqualTo("T1");
  }

  @Test
  @DisplayName("⑤ page-level denied: targetId belongs to a foreign slot context → false + 404")
  void pageBridge_foreignTargetDenied() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenReturn(List.of(targetInfo("T1", CONTEXT_ID)));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T2"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(404);
  }

  @Test
  @DisplayName("⑥ unauthenticated: AuthContext unset (outside AuthFilter) → false + 401")
  void unauthenticated_unauthorized() {
    AuthContext.clear();
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("⑦ missing seam: RelayAuthorizer bean absent (host did not assemble) → false + 503")
  void seamAbsent_serviceUnavailable() {
    interceptor =
        new CdpHandshakeInterceptor(new RelaySeams(absent(), absent()), targetCatalog, connections);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(503);
  }

  @Test
  @DisplayName(
      "⑧ upstream unreachable: transient getTargets throws ChromeUpstreamException → false + 502")
  void upstreamUnreachable_badGateway() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenThrow(
            new ChromeUpstreamException(
                "upstream chrome unreachable", "http://chrome-1:9222", null));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T1"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(502);
  }

  @Test
  @DisplayName("⑨ blank targetId (?targetId=) → false + 400")
  void blankTargetId_badRequest() {
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId="),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(400);
  }

  @Test
  @DisplayName("⑩ full slot: second handshake gets 429 and first reservation remains counted")
  void fullSlot_rejectsWithTooManyRequests() {
    MockHttpServletResponse firstResponse = new MockHttpServletResponse();
    assertThat(
            interceptor.beforeHandshake(
                request("/api/slots/slot-1/cdp"),
                response(firstResponse),
                new TextWebSocketHandler(),
                new HashMap<>()))
        .isTrue();
    MockHttpServletResponse secondResponse = new MockHttpServletResponse();

    assertThat(
            interceptor.beforeHandshake(
                request("/api/slots/slot-1/cdp"),
                response(secondResponse),
                new TextWebSocketHandler(),
                new HashMap<>()))
        .isFalse();
    assertThat(secondResponse.getStatus()).isEqualTo(429);
    assertThat(connections.connectionCount(SLOT_ID)).isEqualTo(1);
  }

  @Test
  @DisplayName("⑪ post-handshake failure releases the reservation")
  void afterHandshakeFailure_releasesReservation() {
    ServerHttpRequest request = request("/api/slots/slot-1/cdp");
    assertThat(
            interceptor.beforeHandshake(
                request,
                response(new MockHttpServletResponse()),
                new TextWebSocketHandler(),
                new HashMap<>()))
        .isTrue();
    assertThat(connections.connectionCount(SLOT_ID)).isEqualTo(1);

    interceptor.afterHandshake(
        request,
        response(new MockHttpServletResponse()),
        new TextWebSocketHandler(),
        new IOException("handshake failed"));

    assertThat(connections.connectionCount(SLOT_ID)).isZero();
  }

  @Test
  @DisplayName("⑫ non-GET handshake: 405 and no reservation")
  void nonGet_rejectedWithoutReservation() {
    ServerHttpRequest request = request("/api/slots/slot-1/cdp");
    ((MockHttpServletRequest) ((ServletServerHttpRequest) request).getServletRequest())
        .setMethod("POST");
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    assertThat(
            interceptor.beforeHandshake(
                request, response(servletResponse), new TextWebSocketHandler(), new HashMap<>()))
        .isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(405);
    assertThat(connections.connectionCount(SLOT_ID)).isZero();
  }

  @Test
  @DisplayName("⑬ missing websocket key: 400 and no reservation")
  void missingKey_rejectedWithoutReservation() {
    MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
    servlet.removeHeader("Sec-WebSocket-Key");
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(servlet),
                response(servletResponse),
                new TextWebSocketHandler(),
                new HashMap<>()))
        .isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(400);
    assertThat(connections.connectionCount(SLOT_ID)).isZero();
  }

  @Test
  @DisplayName("⑭ invalid websocket key: non-base64 or decoded length not 16 -> 400")
  void invalidKey_rejectedWithoutReservation() {
    for (String key : List.of("not-base64!", Base64.getEncoder().encodeToString(new byte[15]))) {
      MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
      servlet.removeHeader("Sec-WebSocket-Key");
      servlet.addHeader("Sec-WebSocket-Key", key);
      MockHttpServletResponse servletResponse = new MockHttpServletResponse();

      assertThat(
              interceptor.beforeHandshake(
                  new ServletServerHttpRequest(servlet),
                  response(servletResponse),
                  new TextWebSocketHandler(),
                  new HashMap<>()))
          .as("key=%s", key)
          .isFalse();
      assertThat(servletResponse.getStatus()).isEqualTo(400);
      assertThat(connections.connectionCount(SLOT_ID)).isZero();
    }
  }

  @Test
  @DisplayName("⑮ missing upgrade headers: 400 and no reservation")
  void missingUpgradeHeaders_rejectedWithoutReservation() {
    for (String header : List.of("Upgrade", "Connection")) {
      MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
      servlet.removeHeader(header);
      MockHttpServletResponse servletResponse = new MockHttpServletResponse();

      assertThat(
              interceptor.beforeHandshake(
                  new ServletServerHttpRequest(servlet),
                  response(servletResponse),
                  new TextWebSocketHandler(),
                  new HashMap<>()))
          .as("missing header=%s", header)
          .isFalse();
      assertThat(servletResponse.getStatus()).isEqualTo(400);
      assertThat(connections.connectionCount(SLOT_ID)).isZero();
    }
  }

  @Test
  @DisplayName("⑯ missing or unsupported websocket version: 426 with Sec-WebSocket-Version: 13")
  void unsupportedVersion_rejectedWithoutReservation() {
    for (String version : List.of("", "12")) {
      MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
      servlet.removeHeader("Sec-WebSocket-Version");
      if (!version.isEmpty()) {
        servlet.addHeader("Sec-WebSocket-Version", version);
      }
      MockHttpServletResponse servletResponse = new MockHttpServletResponse();

      assertThat(
              interceptor.beforeHandshake(
                  new ServletServerHttpRequest(servlet),
                  response(servletResponse),
                  new TextWebSocketHandler(),
                  new HashMap<>()))
          .as("version=%s", version)
          .isFalse();
      assertThat(servletResponse.getStatus()).isEqualTo(426);
      assertThat(servletResponse.getHeader("Sec-WebSocket-Version")).isEqualTo("13");
      assertThat(connections.connectionCount(SLOT_ID)).isZero();
    }
  }

  @Test
  @DisplayName("⑰ Upgrade must be one websocket value: protocol lists are rejected with 400")
  void upgradeHeaderList_rejectedWithoutReservation() {
    for (String upgrade : List.of("h2c, websocket", "websocket, h2c")) {
      MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
      setHeader(servlet, "Upgrade", upgrade);
      MockHttpServletResponse servletResponse = new MockHttpServletResponse();

      assertThat(
              interceptor.beforeHandshake(
                  new ServletServerHttpRequest(servlet),
                  response(servletResponse),
                  new TextWebSocketHandler(),
                  new HashMap<>()))
          .as("Upgrade=%s", upgrade)
          .isFalse();
      assertThat(servletResponse.getStatus()).isEqualTo(400);
      assertThat(connections.connectionCount(SLOT_ID)).isZero();
    }
  }

  @Test
  @DisplayName("⑱ Connection only accepts exact Upgrade/upgrade: mixed case and lists get 400")
  void connectionHeaderMustBeExactToken() {
    for (String connection : List.of("uPgRaDe", "keep-alive, Upgrade", "Upgrade, keep-alive")) {
      MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
      setHeader(servlet, "Connection", connection);
      MockHttpServletResponse servletResponse = new MockHttpServletResponse();

      assertThat(
              interceptor.beforeHandshake(
                  new ServletServerHttpRequest(servlet),
                  response(servletResponse),
                  new TextWebSocketHandler(),
                  new HashMap<>()))
          .as("Connection=%s", connection)
          .isFalse();
      assertThat(servletResponse.getStatus()).isEqualTo(400);
      assertThat(connections.connectionCount(SLOT_ID)).isZero();
    }
  }

  @Test
  @DisplayName("⑲ Spring-compatible single values: websocket + upgrade are accepted")
  void springCompatibleSingleHeaderValues_accepted() {
    MockHttpServletRequest servlet = servletRequest("/api/slots/slot-1/cdp");
    setHeader(servlet, "Upgrade", "websocket");
    setHeader(servlet, "Connection", "upgrade");

    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(servlet),
                response(new MockHttpServletResponse()),
                new TextWebSocketHandler(),
                new HashMap<>()))
        .isTrue();
    assertThat(connections.connectionCount(SLOT_ID)).isEqualTo(1);
  }

  private static void setHeader(MockHttpServletRequest servlet, String name, String value) {
    servlet.removeHeader(name);
    servlet.addHeader(name, value);
  }

  @Test
  @DisplayName("⑳ non-servlet request: handshake fails with 503 and no reservation is taken")
  void nonServletRequest_serviceUnavailableWithoutReservation() {
    ServerHttpRequest request = plainRequest("/api/slots/slot-1/cdp");
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    assertThat(
            interceptor.beforeHandshake(
                request, response(servletResponse), new TextWebSocketHandler(), new HashMap<>()))
        .isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(503);
    assertThat(connections.connectionCount(SLOT_ID)).isZero();
  }

  @Test
  @DisplayName(
      "㉑ afterHandshake on a non-servlet request: reservation lookup falls back to null,"
          + " no release, no throw")
  void afterHandshakeNonServletRequest_doesNotReleaseOrThrow() {
    ServerHttpRequest request = plainRequest("/api/slots/slot-1/cdp");
    RelayManager.ConnectionReservation reservation =
        connections.tryReserve(SLOT_ID, "tester").orElseThrow();

    assertThatCode(
            () ->
                interceptor.afterHandshake(
                    request,
                    response(new MockHttpServletResponse()),
                    new TextWebSocketHandler(),
                    new IOException("handshake failed")))
        .doesNotThrowAnyException();
    assertThat(connections.connectionCount(SLOT_ID)).isEqualTo(1);
    connections.release(SLOT_ID, reservation);
  }

  @Test
  @DisplayName("㉒ afterHandshake on a non-matching path: silent no-op return")
  void afterHandshakeUnknownPath_returnsSilently() {
    ServerHttpRequest request = request("/other/path");

    assertThatCode(
            () ->
                interceptor.afterHandshake(
                    request,
                    response(new MockHttpServletResponse()),
                    new TextWebSocketHandler(),
                    new IOException("handshake failed")))
        .doesNotThrowAnyException();
    assertThat(connections.connectionCount(SLOT_ID)).isZero();
  }

  private static ServerHttpRequest plainRequest(String path) {
    ServerHttpRequest request = mock(ServerHttpRequest.class);
    when(request.getURI()).thenReturn(URI.create("http://localhost" + path));
    when(request.getMethod()).thenReturn(HttpMethod.GET);
    HttpHeaders headers = new HttpHeaders();
    headers.set("Upgrade", "websocket");
    headers.set("Connection", "Upgrade");
    headers.set("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==");
    headers.set("Sec-WebSocket-Version", "13");
    when(request.getHeaders()).thenReturn(headers);
    return request;
  }

  private static ServerHttpRequest request(String pathWithQuery) {
    return new ServletServerHttpRequest(servletRequest(pathWithQuery));
  }

  private static MockHttpServletRequest servletRequest(String pathWithQuery) {
    int queryStart = pathWithQuery.indexOf('?');
    MockHttpServletRequest servlet =
        new MockHttpServletRequest(
            "GET", queryStart < 0 ? pathWithQuery : pathWithQuery.substring(0, queryStart));
    if (queryStart >= 0) {
      servlet.setQueryString(pathWithQuery.substring(queryStart + 1));
    }
    servlet.addHeader("Upgrade", "websocket");
    servlet.addHeader("Connection", "Upgrade");
    servlet.addHeader("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==");
    servlet.addHeader("Sec-WebSocket-Version", "13");
    return servlet;
  }

  private static ServletServerHttpResponse response(MockHttpServletResponse servletResponse) {
    return new ServletServerHttpResponse(servletResponse);
  }

  private static JsonNode targetInfo(String targetId, String contextId) {
    return Json.MAPPER.readTree(
        "{\"targetId\":\""
            + targetId
            + "\",\"type\":\"page\",\"title\":\"about:blank\",\"url\":\"http://x/\",\"browserContextId\":\""
            + contextId
            + "\"}");
  }

  private static final class NoopHooks implements CdpRelayHooks {

    @Override
    public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
      throw new UnsupportedOperationException("not invoked during handshake");
    }

    @Override
    public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
      throw new UnsupportedOperationException("not invoked during handshake");
    }
  }

}
