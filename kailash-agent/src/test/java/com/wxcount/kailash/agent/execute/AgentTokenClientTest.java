/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.ServiceUnavailableException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTokenClientTest {

  private FakeLoginServer server;
  private AgentTokenClient client;

  @BeforeEach
  void setUp() throws IOException {
    server = new FakeLoginServer();
    client = new AgentTokenClient(server.baseUrl(), "agent-1", "pw", Duration.ofSeconds(5));
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void firstUseLogsInAndCachesUntilFarFromExpiry() {
    server.tokenToReturn = "tok-1";
    server.expiresAt = Instant.now().plus(Duration.ofHours(12));

    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-1");

    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-1");
    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-1");
    assertThat(server.loginCount.get()).isEqualTo(1);
  }

  @Test
  void nearExpiryRefreshesToken() {
    server.tokenToReturn = "tok-old";
    server.expiresAt = Instant.now().plus(Duration.ofMinutes(30));
    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-old");

    server.tokenToReturn = "tok-new";
    server.expiresAt = Instant.now().plus(Duration.ofHours(12));
    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-new");
    assertThat(server.loginCount.get()).isEqualTo(2);
  }

  @Test
  void refreshFailureWithStillValidOldTokenDegrades() {
    server.tokenToReturn = "tok-old";
    server.expiresAt = Instant.now().plus(Duration.ofMinutes(30));
    assertThat(client.authorizationHeader()).isEqualTo("Bearer tok-old");

    server.failNextLogins = true;
    assertThat(client.authorizationHeader())
        .as("换新失败但旧 token 仍有效 → 降级用旧值（warn），不抛")
        .isEqualTo("Bearer tok-old");
    assertThat(server.loginCount.get()).isEqualTo(2);
  }

  @Test
  void noUsableTokenLoginFailureThrows() {
    server.failNextLogins = true;

    assertThatThrownBy(() -> client.authorizationHeader())
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void unresponsiveControlPlaneLoginThrowsServiceUnavailable() throws IOException {
    try (java.net.ServerSocket silent = new java.net.ServerSocket(0)) {
      AgentTokenClient unresponsive =
          new AgentTokenClient(
              "http://127.0.0.1:" + silent.getLocalPort(), "agent-1", "pw", Duration.ofMillis(500));

      assertThatThrownBy(unresponsive::authorizationHeader)
          .isInstanceOf(ServiceUnavailableException.class)
          .hasCauseInstanceOf(org.springframework.web.client.ResourceAccessException.class);
    }
  }

  @Test
  void loginResponseWithoutTokenRejected() {
    server.tokenToReturn = "";
    server.expiresAt = Instant.now().plus(Duration.ofHours(12));

    assertThatThrownBy(() -> client.authorizationHeader())
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("no token");
  }

  @Test
  void loginRequestCarriesContentLength() {
    server.tokenToReturn = "tok-1";
    server.expiresAt = Instant.now().plus(Duration.ofHours(12));

    client.authorizationHeader();

    assertThat(server.contentLengthHeaders).hasSize(1);
    assertThat(server.contentLengthHeaders.get(0))
        .isEqualTo(String.valueOf(server.loginBodyBytes.get(0)));
    assertThat(server.transferEncodings).containsExactly((String) null);
  }

  static class FakeLoginServer {

    final AtomicInteger loginCount = new AtomicInteger();
    final List<String> requestBodies = new ArrayList<>();
    final List<String> contentLengthHeaders = new ArrayList<>();
    final List<String> transferEncodings = new ArrayList<>();
    final List<Integer> loginBodyBytes = new ArrayList<>();
    volatile String tokenToReturn = "tok-1";
    volatile Instant expiresAt = Instant.now().plus(Duration.ofHours(12));
    volatile boolean failNextLogins;

    private final HttpServer httpServer;

    FakeLoginServer() throws IOException {
      httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
      httpServer.createContext("/api/auth/login", this::handleLogin);
      httpServer.start();
    }

    private void handleLogin(HttpExchange exchange) throws IOException {
      loginCount.incrementAndGet();
      contentLengthHeaders.add(exchange.getRequestHeaders().getFirst("Content-Length"));
      transferEncodings.add(exchange.getRequestHeaders().getFirst("Transfer-Encoding"));
      byte[] requestBodyBytes = exchange.getRequestBody().readAllBytes();
      loginBodyBytes.add(requestBodyBytes.length);
      requestBodies.add(new String(requestBodyBytes, StandardCharsets.UTF_8));
      try {
        if (failNextLogins) {
          exchange.sendResponseHeaders(503, -1);
          return;
        }
        String body = "{\"token\":\"" + tokenToReturn + "\",\"expiresAt\":\"" + expiresAt + "\"}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
      } finally {
        exchange.close();
      }
    }

    String baseUrl() {
      return "http://localhost:" + httpServer.getAddress().getPort();
    }

    void close() {
      httpServer.stop(0);
    }
  }
}
