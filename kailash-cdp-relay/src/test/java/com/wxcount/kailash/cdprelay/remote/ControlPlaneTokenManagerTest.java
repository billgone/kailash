/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.ServiceUnavailableException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ControlPlaneTokenManagerTest {

  private FakeLoginServer server;

  @BeforeEach
  void setUp() throws IOException {
    server = new FakeLoginServer();
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  @DisplayName("preset service token: used as-is, zero logins")
  void presetServiceTokenIsUsedWithoutLogin() {
    ControlPlaneTokenManager manager = manager("svc-1", "u", "p");

    assertThat(manager.authorization()).isEqualTo("Bearer svc-1");
    assertThat(server.loginCount.get()).isZero();
  }

  @Test
  @DisplayName("no token and no login credentials: fail-fast with configuration guidance")
  void noTokenNoCredentialsThrows() {
    ControlPlaneTokenManager manager = manager(null, null, null);

    assertThatThrownBy(manager::authorization)
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("login credentials are not configured");
  }

  @Test
  @DisplayName("login success: token cached and used as Bearer header")
  void loginObtainsToken() {
    ControlPlaneTokenManager manager = manager(null, "relay-svc", "pw");

    assertThat(manager.authorization()).isEqualTo("Bearer tok-1");
    assertThat(server.loginCount.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("login HTTP failure: debug-traced then wrapped as ServiceUnavailableException")
  void loginHttpErrorDebugsAndThrows() {
    server.failNextLogins = true;
    ControlPlaneTokenManager manager = manager(null, "relay-svc", "pw");

    assertThatThrownBy(manager::authorization)
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("login failed");
  }

  @Test
  @DisplayName(
      "control plane unreachable: debug-traced then wrapped as ServiceUnavailableException")
  void unreachableControlPlaneDebugsAndThrows() throws IOException {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    ControlPlaneTokenManager manager =
        new ControlPlaneTokenManager(
            RestClient.builder().baseUrl("http://127.0.0.1:" + port).build(),
            null,
            "relay-svc",
            "pw");

    assertThatThrownBy(manager::authorization)
        .isInstanceOf(ServiceUnavailableException.class)
        .hasCauseInstanceOf(org.springframework.web.client.ResourceAccessException.class);
  }

  private ControlPlaneTokenManager manager(String serviceToken, String username, String password) {
    RestClient restClient = RestClient.builder().baseUrl(server.baseUrl()).build();
    return new ControlPlaneTokenManager(restClient, serviceToken, username, password);
  }

  static class FakeLoginServer {

    final AtomicInteger loginCount = new AtomicInteger();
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
