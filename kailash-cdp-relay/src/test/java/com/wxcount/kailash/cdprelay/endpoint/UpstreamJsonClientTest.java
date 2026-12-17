/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpstreamJsonClientTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(3);

  private HttpServer server;
  private String base;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  @DisplayName("① normal GET: 2xx + valid JSON → parsed JSON tree")
  void get_parsesJson() {
    respond(
        "/json/version",
        200,
        "{\"Browser\":\"Chrome/149\",\"webSocketDebuggerUrl\":\"ws://x/devtools/browser/1\"}");
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    JsonNode node = client.get(base + "/json/version");

    assertThat(node.path("Browser").asString()).isEqualTo("Chrome/149");
  }

  @Test
  @DisplayName("② non-2xx (500) → ChromeUpstreamException (fail-fast, no fallback)")
  void get_non2xxThrows() {
    respond("/json/version", 500, "boom");
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    assertThatThrownBy(() -> client.get(base + "/json/version"))
        .isInstanceOf(ChromeUpstreamException.class)
        .hasMessageContaining("500");
  }

  @Test
  @DisplayName("③ upstream returns invalid JSON → ChromeUpstreamException")
  void get_invalidJsonThrows() {
    respond("/json/version", 200, "not-json{");
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    assertThatThrownBy(() -> client.get(base + "/json/version"))
        .isInstanceOf(ChromeUpstreamException.class)
        .hasMessageContaining("invalid JSON");
  }

  @Test
  @DisplayName("④ connection unreachable (loopback port not listening) → ChromeUpstreamException")
  void get_unreachableThrows() {
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    assertThatThrownBy(() -> client.get("http://127.0.0.1:1/json/version"))
        .isInstanceOf(ChromeUpstreamException.class)
        .hasMessageContaining("unreachable");
  }

  @Test
  @DisplayName("⑤ browserWsUrl: resolves the /json/version webSocketDebuggerUrl")
  void browserWsUrl_resolves() {
    respond(
        "/json/version",
        200,
        "{\"Browser\":\"Chrome/149\",\"webSocketDebuggerUrl\":\"ws://chrome-1:9222/devtools/browser/abc\"}");
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    assertThat(client.browserWsUrl(base)).isEqualTo("ws://chrome-1:9222/devtools/browser/abc");
  }

  @Test
  @DisplayName(
      "⑥ response missing webSocketDebuggerUrl → ChromeUpstreamException (fail-fast, no"
          + " internal address leak)")
  void browserWsUrl_missingFieldThrows() {
    respond("/json/version", 200, "{\"Browser\":\"Chrome/149\"}");
    UpstreamJsonClient client = new UpstreamJsonClient(TIMEOUT);

    assertThatThrownBy(() -> client.browserWsUrl(base))
        .isInstanceOf(ChromeUpstreamException.class)
        .hasMessageContaining("webSocketDebuggerUrl");
  }

  private void respond(String path, int status, String body) {
    server.createContext(
        path,
        exchange -> {
          byte[] payload = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status, payload.length);
          exchange.getResponseBody().write(payload);
          exchange.close();
        });
  }
}
