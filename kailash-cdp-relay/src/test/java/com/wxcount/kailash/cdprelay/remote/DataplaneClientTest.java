/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.core.Json;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.ResourceAccessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class DataplaneClientTest {

  private static final String AUTHORIZE_PATH = "/api/internal/dataplane/cdp-relay/authorize";
  private static final String ALIVE_PATH = "/api/internal/dataplane/cdp-relay/alive";
  private static final String LOGIN_PATH = "/api/auth/login";
  private static final String CATEGORIES_PATH = "/api/categories";
  private static final String SERVICE_TOKEN = "service-token";
  private static final Duration TIMEOUT = Duration.ofSeconds(2);
  private static final Instant EXPIRES_AT = Instant.parse("2026-10-24T12:34:56Z");

  private static final RelayAuthorization AUTHORIZATION =
      new RelayAuthorization(
          "slot-1",
          "chrome",
          "context-1",
          "chrome-1",
          "http://chrome-1:9222",
          EXPIRES_AT,
          "user-1",
          "relay-user",
          UserRole.AGENT);

  private static final String AUTHORIZATION_JSON =
      "{\"slotId\":\"slot-1\",\"category\":\"chrome\",\"contextId\":\"context-1\","
          + "\"instanceName\":\"chrome-1\",\"chromeHttpBase\":\"http://chrome-1:9222\","
          + "\"expiresAt\":\"2026-10-24T12:34:56Z\",\"userId\":\"user-1\","
          + "\"username\":\"relay-user\",\"role\":\"AGENT\"}";

  private HttpServer server;
  private String controlPlaneUrl;
  private final AtomicReference<String> seenAuthorization = new AtomicReference<>();
  private final AtomicReference<String> seenMethod = new AtomicReference<>();
  private final AtomicReference<String> seenBody = new AtomicReference<>();

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.start();
    controlPlaneUrl = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  @DisplayName(
      "authorize 200: all nine response fields deserialized, expiresAt and role keep target types")
  void authorize200DeserializesAllFields() {
    respond(AUTHORIZE_PATH, 200, AUTHORIZATION_JSON);

    RelayAuthorization actual = client().authorize("slot-1", "Bearer user-token");

    assertThat(actual).isEqualTo(AUTHORIZATION);
    assertThat(actual.expiresAt()).isEqualTo(EXPIRES_AT);
    assertThat(actual.role()).isEqualTo(UserRole.AGENT);
    assertThat(seenMethod.get()).isEqualTo("POST");
    assertThat(Json.MAPPER.readTree(seenBody.get()))
        .isEqualTo(Json.MAPPER.readTree("{\"slotId\":\"slot-1\"}"));
  }

  @ParameterizedTest(name = "rawCredentials={0} sends no Authorization header")
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t"})
  void authorizeWithoutRawCredentialsOmitsAuthorizationHeader(String rawCredentials) {
    respond(AUTHORIZE_PATH, 200, AUTHORIZATION_JSON);

    client().authorize("slot-1", rawCredentials);

    assertThat(seenAuthorization.get()).isNull();
  }

  @Test
  @DisplayName("authorize with raw credentials: Authorization header passed through verbatim")
  void authorizeWithRawCredentialsSendsHeaderVerbatim() {
    respond(AUTHORIZE_PATH, 200, AUTHORIZATION_JSON);

    client().authorize("slot-1", "Basic abc");

    assertThat(seenAuthorization.get()).isEqualTo("Basic abc");
  }

  @Test
  @DisplayName(
      "alive 200: returns the alive subset, carrying the service token and the full request list")
  void alive200DeserializesSubsetAndSendsServiceToken() {
    respond(ALIVE_PATH, 200, "{\"alive\":[\"slot-2\",\"slot-1\"]}");

    Set<String> alive = client().alive(List.of("slot-1", "slot-2", "slot-3"));

    assertThat(alive).containsExactlyInAnyOrder("slot-1", "slot-2");
    assertThat(seenAuthorization.get()).isEqualTo("Bearer " + SERVICE_TOKEN);
    assertThat(seenMethod.get()).isEqualTo("POST");
    assertThat(Json.MAPPER.readTree(seenBody.get()))
        .isEqualTo(Json.MAPPER.readTree("{\"slotIds\":[\"slot-1\",\"slot-2\",\"slot-3\"]}"));
  }

  @Test
  @DisplayName(
      "no explicit token configured: alive logs in first and caches, later requests reuse the same token")
  void aliveWithoutExplicitTokenLogsInAndCachesToken() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger aliveRequests = new AtomicInteger();
    AtomicReference<String> loginBody = new AtomicReference<>();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          loginBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          writeResponse(
              exchange, 200, "{\"token\":\"login-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        ALIVE_PATH,
        exchange -> {
          aliveRequests.incrementAndGet();
          seenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          writeResponse(exchange, 200, "{\"alive\":[\"slot-1\"]}");
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, null, "relay-agent", "secret", TIMEOUT);

    assertThat(loginClient.alive(List.of("slot-1"))).containsExactly("slot-1");
    assertThat(loginClient.alive(List.of("slot-1"))).containsExactly("slot-1");

    assertThat(loginRequests).hasValue(1);
    assertThat(aliveRequests).hasValue(2);
    assertThat(seenAuthorization).hasValue("Bearer login-token");
    assertThat(Json.MAPPER.readTree(loginBody.get()))
        .isEqualTo(Json.MAPPER.readTree("{\"username\":\"relay-agent\",\"password\":\"secret\"}"));
  }

  @Test
  @DisplayName("alive 401: re-logins once, second request carries the new token")
  void alive401ReloginsAndRetriesWithNewToken() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger aliveRequests = new AtomicInteger();
    AtomicReference<String> firstAuthorization = new AtomicReference<>();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          writeResponse(
              exchange, 200, "{\"token\":\"fresh-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        ALIVE_PATH,
        exchange -> {
          int requestNumber = aliveRequests.incrementAndGet();
          String authorization = exchange.getRequestHeaders().getFirst("Authorization");
          if (requestNumber == 1) {
            firstAuthorization.set(authorization);
            writeResponse(exchange, 401, "{\"message\":\"expired\"}");
          } else {
            seenAuthorization.set(authorization);
            writeResponse(exchange, 200, "{\"alive\":[\"slot-1\"]}");
          }
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, "expired-token", "relay-agent", "secret", TIMEOUT);

    assertThat(loginClient.alive(List.of("slot-1"))).containsExactly("slot-1");

    assertThat(aliveRequests).hasValue(2);
    assertThat(loginRequests).hasValue(1);
    assertThat(firstAuthorization).hasValue("Bearer expired-token");
    assertThat(seenAuthorization).hasValue("Bearer fresh-token");
  }

  @Test
  @DisplayName(
      "alive 401 with no account configured: cannot retry, 401 passed through immediately, no login")
  void alive401WithoutLoginCredentialsThrowsImmediately() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger aliveRequests = new AtomicInteger();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          writeResponse(
              exchange, 200, "{\"token\":\"fresh-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        ALIVE_PATH,
        exchange -> {
          aliveRequests.incrementAndGet();
          writeResponse(exchange, 401, "{\"message\":\"expired\"}");
        });
    DataplaneClient tokenOnlyClient =
        new DataplaneClient(controlPlaneUrl, SERVICE_TOKEN, null, null, TIMEOUT);

    assertThatThrownBy(() -> tokenOnlyClient.alive(List.of("slot-1")))
        .isInstanceOf(UnauthorizedException.class)
        .hasMessage("expired");
    assertThat(aliveRequests).hasValue(1);
    assertThat(loginRequests).hasValue(0);
  }

  @Test
  @DisplayName(
      "categories 401 with no account configured: cannot retry, 401 passed through immediately, no login")
  void categories401WithoutLoginCredentialsThrowsImmediately() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger categoryRequests = new AtomicInteger();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          writeResponse(
              exchange, 200, "{\"token\":\"fresh-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        CATEGORIES_PATH,
        exchange -> {
          categoryRequests.incrementAndGet();
          writeResponse(exchange, 401, "{\"message\":\"expired\"}");
        });
    DataplaneClient tokenOnlyClient =
        new DataplaneClient(controlPlaneUrl, SERVICE_TOKEN, null, null, TIMEOUT);

    assertThatThrownBy(() -> tokenOnlyClient.categories())
        .isInstanceOf(UnauthorizedException.class)
        .hasMessage("expired");
    assertThat(categoryRequests).hasValue(1);
    assertThat(loginRequests).hasValue(0);
  }

  @Test
  @DisplayName(
      "categories connection failure: mapped to ServiceUnavailableException, network cause preserved")
  void categoriesConnectionFailureMapsToServiceUnavailable() throws IOException {
    int unusedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      unusedPort = socket.getLocalPort();
    }
    DataplaneClient unreachable =
        new DataplaneClient(
            "http://127.0.0.1:" + unusedPort, SERVICE_TOKEN, null, null, Duration.ofMillis(200));

    assertThatThrownBy(unreachable::categories)
        .isInstanceOf(ServiceUnavailableException.class)
        .hasCauseInstanceOf(ResourceAccessException.class);
  }

  @Test
  @DisplayName("categories 401: expired explicit token re-logins, GET retry carries the new token")
  void categories401ReloginsAndRetriesGetWithNewToken() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger categoryRequests = new AtomicInteger();
    AtomicReference<String> firstAuthorization = new AtomicReference<>();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          writeResponse(
              exchange, 200, "{\"token\":\"fresh-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        CATEGORIES_PATH,
        exchange -> {
          int requestNumber = categoryRequests.incrementAndGet();
          String authorization = exchange.getRequestHeaders().getFirst("Authorization");
          if (requestNumber == 1) {
            firstAuthorization.set(authorization);
            writeResponse(exchange, 401, "{\"message\":\"expired\"}");
          } else {
            seenMethod.set(exchange.getRequestMethod());
            seenAuthorization.set(authorization);
            writeResponse(
                exchange,
                200,
                "[{\"category\":\"chrome\",\"specType\":\"com.wxcount.kailash.plugin.chrome."
                    + "ChromeSlotSpec\",\"supportedVersions\":[],\"sdkVersion\":\"0.5.0\","
                    + "\"enabled\":true,\"instanceCount\":1,\"healthyCount\":1,"
                    + "\"totalCapacity\":50,\"totalUsed\":0}]");
          }
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, "expired-token", "relay-agent", "secret", TIMEOUT);

    List<CategoryInfo> categories = loginClient.categories();

    assertThat(categories).hasSize(1);
    assertThat(categories.get(0).sdkVersion()).isEqualTo("0.5.0");
    assertThat(categoryRequests).hasValue(2);
    assertThat(loginRequests).hasValue(1);
    assertThat(firstAuthorization).hasValue("Bearer expired-token");
    assertThat(seenAuthorization).hasValue("Bearer fresh-token");
    assertThat(seenMethod).hasValue("GET");
  }

  @Test
  @DisplayName(
      "authorize 401: no service-account login retry, 401 passed through after a single request")
  void authorize401DoesNotRetryWithServiceLogin() {
    AtomicInteger loginRequests = new AtomicInteger();
    AtomicInteger authorizeRequests = new AtomicInteger();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          loginRequests.incrementAndGet();
          writeResponse(
              exchange, 200, "{\"token\":\"fresh-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        AUTHORIZE_PATH,
        exchange -> {
          authorizeRequests.incrementAndGet();
          seenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          writeResponse(exchange, 401, "{\"message\":\"still-unauthorized\"}");
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, "expired-token", "relay-agent", "secret", TIMEOUT);

    assertThatThrownBy(() -> loginClient.authorize("slot-1", "Bearer user-token"))
        .isInstanceOf(UnauthorizedException.class)
        .hasMessage("still-unauthorized");
    assertThat(loginRequests).hasValue(0);
    assertThat(authorizeRequests).hasValue(1);
    assertThat(seenAuthorization).hasValue("Bearer user-token");
  }

  @Test
  @DisplayName("login failure: mapped to ServiceUnavailableException, no dataplane request sent")
  void loginFailureMapsToServiceUnavailable() {
    AtomicInteger aliveRequests = new AtomicInteger();
    respond(LOGIN_PATH, 401, "{\"message\":\"bad service credentials\"}");
    server.createContext(
        ALIVE_PATH,
        exchange -> {
          aliveRequests.incrementAndGet();
          writeResponse(exchange, 200, "{\"alive\":[]}");
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, null, "relay-agent", "wrong", TIMEOUT);

    assertThatThrownBy(() -> loginClient.alive(List.of("slot-1")))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessage("bad service credentials");
    assertThat(aliveRequests).hasValue(0);
  }

  @Test
  @DisplayName(
      "login, authorize and alive requests: Content-Length equals the body bytes, no Transfer-Encoding")
  void loginAuthorizeAndAliveCarryContentLength() {
    AtomicReference<String> loginContentLength = new AtomicReference<>();
    AtomicReference<String> loginTransferEncoding = new AtomicReference<>();
    AtomicInteger loginBodyBytes = new AtomicInteger();
    AtomicReference<String> authorizeContentLength = new AtomicReference<>();
    AtomicReference<String> authorizeTransferEncoding = new AtomicReference<>();
    AtomicInteger authorizeBodyBytes = new AtomicInteger();
    AtomicReference<String> aliveContentLength = new AtomicReference<>();
    AtomicReference<String> aliveTransferEncoding = new AtomicReference<>();
    AtomicInteger aliveBodyBytes = new AtomicInteger();
    server.createContext(
        LOGIN_PATH,
        exchange -> {
          recordRequest(exchange, loginContentLength, loginTransferEncoding, loginBodyBytes);
          writeResponse(
              exchange, 200, "{\"token\":\"login-token\",\"expiresAt\":\"2026-10-24T12:34:56Z\"}");
        });
    server.createContext(
        AUTHORIZE_PATH,
        exchange -> {
          recordRequest(
              exchange, authorizeContentLength, authorizeTransferEncoding, authorizeBodyBytes);
          writeResponse(exchange, 200, AUTHORIZATION_JSON);
        });
    server.createContext(
        ALIVE_PATH,
        exchange -> {
          recordRequest(exchange, aliveContentLength, aliveTransferEncoding, aliveBodyBytes);
          writeResponse(exchange, 200, "{\"alive\":[\"slot-1\"]}");
        });
    DataplaneClient loginClient =
        new DataplaneClient(controlPlaneUrl, null, "relay-agent", "secret", TIMEOUT);

    loginClient.authorize("slot-1", "Bearer user-token");
    loginClient.alive(List.of("slot-1"));

    assertThat(loginContentLength.get()).isEqualTo(String.valueOf(loginBodyBytes.get()));
    assertThat(loginTransferEncoding.get()).isNull();
    assertThat(authorizeContentLength.get()).isEqualTo(String.valueOf(authorizeBodyBytes.get()));
    assertThat(authorizeTransferEncoding.get()).isNull();
    assertThat(aliveContentLength.get()).isEqualTo(String.valueOf(aliveBodyBytes.get()));
    assertThat(aliveTransferEncoding.get()).isNull();
  }

  static Stream<Arguments> errorStatusMappings() {
    return Stream.of(
        Arguments.of(400, ServiceUnavailableException.class),
        Arguments.of(401, UnauthorizedException.class),
        Arguments.of(403, ForbiddenException.class),
        Arguments.of(404, NotFoundException.class),
        Arguments.of(409, ConflictException.class),
        Arguments.of(410, BusinessException.class),
        Arguments.of(500, ServiceUnavailableException.class),
        Arguments.of(502, ServiceUnavailableException.class));
  }

  @ParameterizedTest(name = "HTTP {0} maps to {1}, body.message passed through verbatim")
  @MethodSource("errorStatusMappings")
  void authorizeErrorStatusMapsToExpectedException(
      int status, Class<? extends BaseException> expectedType) {
    String message = "control-plane-detail-" + status;
    respond(AUTHORIZE_PATH, status, "{\"code\":\"TEST-1\",\"message\":\"" + message + "\"}");

    Throwable thrown = catchThrowable(() -> client().authorize("slot-1", "Bearer user-token"));

    assertThat(thrown).isInstanceOf(expectedType).hasMessage(message);
    if (status == 410) {
      assertThat(((BaseException) thrown).getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TTL_EXPIRED);
    } else {

      assertThat(((BaseException) thrown).getErrorCode())
          .isNotEqualTo(SlotErrorCode.SLOT_TTL_EXPIRED);
    }
  }

  @Test
  @DisplayName(
      "authorize read timeout: mapped to ServiceUnavailableException, network cause preserved")
  void authorizeTimeoutMapsToServiceUnavailable() {
    CountDownLatch responseGate = new CountDownLatch(1);
    server.createContext(
        AUTHORIZE_PATH,
        exchange -> {
          try {
            if (!responseGate.await(5, TimeUnit.SECONDS)) {
              throw new IOException("test response gate timed out");
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
          }
          writeResponse(exchange, 200, AUTHORIZATION_JSON);
        });

    try {
      assertThatThrownBy(() -> client(Duration.ofMillis(100)).authorize("slot-1", null))
          .isInstanceOf(ServiceUnavailableException.class)
          .hasCauseInstanceOf(ResourceAccessException.class);
    } finally {
      responseGate.countDown();
    }
  }

  @Test
  @DisplayName(
      "authorize connection failure: mapped to ServiceUnavailableException, network cause preserved")
  void authorizeConnectionFailureMapsToServiceUnavailable() throws IOException {
    int unusedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      unusedPort = socket.getLocalPort();
    }
    DataplaneClient unreachable =
        new DataplaneClient(
            "http://127.0.0.1:" + unusedPort, SERVICE_TOKEN, null, null, Duration.ofMillis(200));

    assertThatThrownBy(() -> unreachable.authorize("slot-1", null))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasCauseInstanceOf(ResourceAccessException.class);
  }

  private DataplaneClient client() {
    return client(TIMEOUT);
  }

  private DataplaneClient client(Duration timeout) {
    return new DataplaneClient(controlPlaneUrl, SERVICE_TOKEN, null, null, timeout);
  }

  private void respond(String path, int status, String body) {
    server.createContext(
        path,
        exchange -> {
          seenMethod.set(exchange.getRequestMethod());
          seenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          seenBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          writeResponse(exchange, status, body);
        });
  }

  private static void recordRequest(
      HttpExchange exchange,
      AtomicReference<String> contentLength,
      AtomicReference<String> transferEncoding,
      AtomicInteger bodyBytes)
      throws IOException {
    contentLength.set(exchange.getRequestHeaders().getFirst("Content-Length"));
    transferEncoding.set(exchange.getRequestHeaders().getFirst("Transfer-Encoding"));
    bodyBytes.set(exchange.getRequestBody().readAllBytes().length);
  }

  private static void writeResponse(HttpExchange exchange, int status, String body)
      throws IOException {
    byte[] payload = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, payload.length);
    try (OutputStream output = exchange.getResponseBody()) {
      output.write(payload);
    } finally {
      exchange.close();
    }
  }
}
