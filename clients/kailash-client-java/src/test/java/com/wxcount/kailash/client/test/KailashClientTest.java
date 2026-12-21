/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ClientException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HeaderProvider;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.common.rest.HttpMessageSerializer;
import com.wxcount.common.rest.RemoteErrorMapper;
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.AgentMetricsControllerApi;
import com.wxcount.kailash.client.api.AuditControllerApi;
import com.wxcount.kailash.client.api.AuthControllerApi;
import com.wxcount.kailash.client.api.CategoryControllerApi;
import com.wxcount.kailash.client.api.InstanceControllerApi;
import com.wxcount.kailash.client.api.ProbeControllerApi;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.client.api.SlotListControllerApi;
import com.wxcount.kailash.client.api.SlotStatsControllerApi;
import com.wxcount.kailash.client.api.TenantControllerApi;
import com.wxcount.kailash.client.api.UsageControllerApi;
import com.wxcount.kailash.client.api.UserControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import tools.jackson.databind.exc.InvalidTypeIdException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("KailashClient")
class KailashClientTest {

  private static final String SLOT_JSON =
      "{\"slotId\":\"kg_ab12cd34\",\"category\":\"client-test\",\"resourceName\":\"kg_ab12cd34_demo\","
          + "\"connection\":{\"category\":\"client-test\",\"scheme\":\"http\",\"host\":\"10.0.0.5\","
          + "\"port\":9200},"
          + "\"urls\":{\"http\":\"http://10.0.0.5:9200\"},"
          + "\"status\":\"PROVISIONED\"}";

  private static final String ERROR_JSON =
      "{\"code\":\"AUTH-1002\",\"message\":\"bad credentials\","
          + "\"messageKey\":\"kailash.auth.bad_credentials\",\"args\":[]}";

  private static final String SNAPSHOT_JSON =
      "{\"snapshotId\":\"snapshot-1\",\"slotId\":\"kg_ab12cd34\","
          + "\"createdAt\":\"2026-12-21T00:00:00Z\",\"autoDeleteOnRelease\":true}";

  private record RecordedRequest(
      String method,
      String path,
      String authorization,
      String contentType,
      String contentLength,
      String transferEncoding,
      Map<String, String> headers,
      String body) {}

  private static HttpServer server;
  private static java.util.concurrent.ExecutorService serverExecutor;
  private static String baseUrl;

  private static final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
  private static final AtomicReference<String> loginMode = new AtomicReference<>("ok");
  private static final AtomicReference<String> logoutMode = new AtomicReference<>("ok");
  private static final AtomicReference<String> categoriesMode = new AtomicReference<>("ok");
  private static final AtomicReference<Boolean> blockAuthenticatedRequest =
      new AtomicReference<>(false);
  private static final AtomicReference<Boolean> blockFirstConcurrentCategoriesRequest =
      new AtomicReference<>(false);
  private static final AtomicInteger loginCount = new AtomicInteger();
  private static final AtomicInteger concurrentCategoriesRequestSequence = new AtomicInteger();
  private static CountDownLatch slowEntered;
  private static CountDownLatch slowRelease;
  private static CountDownLatch authenticatedRequestEntered;
  private static CountDownLatch authenticatedRequestRelease;
  private static CountDownLatch firstConcurrentCategoriesRequestEntered;
  private static CountDownLatch firstConcurrentCategoriesRequestConfirmed;
  private static CountDownLatch subsequentConcurrentCategoriesRequestEntered;
  private static CountDownLatch firstConcurrentCategoriesRequestRelease;
  private static CountDownLatch authenticationSwitchStarted;

  @BeforeAll
  static void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serverExecutor = Executors.newCachedThreadPool();
    server.setExecutor(serverExecutor);

    server.createContext(
        "/api/auth/login",
        exchange -> {
          record(exchange);
          int count = loginCount.incrementAndGet();
          if ("unauthorized".equals(loginMode.get())) {
            respond(exchange, 401, ERROR_JSON);
            return;
          }
          if ("missing".equals(loginMode.get())) {
            respond(exchange, 200, "{\"expiresAt\":\"2026-12-21T00:00:00Z\"}");
            return;
          }
          respond(
              exchange,
              200,
              "{\"token\":\"tok-" + count + "\",\"expiresAt\":\"2026-12-21T00:00:00Z\"}");
        });
    server.createContext(
        "/api/auth/logout",
        exchange -> {
          record(exchange);
          if (blockFirstConcurrentCategoriesRequest.get()) {
            authenticationSwitchStarted.countDown();
          }
          if ("error".equals(logoutMode.get())) {
            respond(exchange, 401, ERROR_JSON);
          } else {
            respond(exchange, 204, null);
          }
        });
    server.createContext(
        "/api/categories",
        exchange -> {
          record(exchange);
          if (blockAuthenticatedRequest.get()
              && exchange.getRequestHeaders().getFirst("Authorization") != null) {
            authenticatedRequestEntered.countDown();
            try {
              authenticatedRequestRelease.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          if (blockFirstConcurrentCategoriesRequest.get()) {
            int requestSequence = concurrentCategoriesRequestSequence.incrementAndGet();
            if (requestSequence == 1) {
              firstConcurrentCategoriesRequestEntered.countDown();
              try {
                if (!firstConcurrentCategoriesRequestRelease.await(5, TimeUnit.SECONDS)) {
                  respond(exchange, 500, ERROR_JSON);
                  return;
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                respond(exchange, 500, ERROR_JSON);
                return;
              }
            } else if (requestSequence == 2) {
              subsequentConcurrentCategoriesRequestEntered.countDown();
            }
          }
          if ("unauthorized".equals(categoriesMode.get())) {
            respond(exchange, 401, ERROR_JSON);
          } else {
            respond(exchange, 200, "[]");
          }
        });
    server.createContext(
        "/api/slots",
        exchange -> {
          record(exchange);
          respond(exchange, 200, SLOT_JSON);
        });
    server.createContext(
        "/api/slots/",
        exchange -> {
          record(exchange);
          String path = exchange.getRequestURI().getPath();
          if (path.endsWith("/snapshot")) {
            respond(exchange, 200, SNAPSHOT_JSON);
          } else if (path.endsWith("/restore") || "DELETE".equals(exchange.getRequestMethod())) {
            respond(exchange, 204, null);
          } else {
            respond(exchange, 400, ERROR_JSON);
          }
        });
    server.createContext(
        "/api/slow",
        exchange -> {
          slowEntered.countDown();
          try {
            slowRelease.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          respond(exchange, 200, "[]");
        });
    server.createContext(
        "/api/bad",
        exchange -> {
          record(exchange);
          respond(exchange, 400, ERROR_JSON);
        });

    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @BeforeEach
  void reset() {
    requests.clear();
    loginMode.set("ok");
    logoutMode.set("ok");
    categoriesMode.set("ok");
    blockAuthenticatedRequest.set(false);
    blockFirstConcurrentCategoriesRequest.set(false);
    loginCount.set(0);
    concurrentCategoriesRequestSequence.set(0);
    slowEntered = new CountDownLatch(1);
    slowRelease = new CountDownLatch(1);
    authenticatedRequestEntered = new CountDownLatch(1);
    authenticatedRequestRelease = new CountDownLatch(1);
    firstConcurrentCategoriesRequestEntered = new CountDownLatch(1);
    firstConcurrentCategoriesRequestConfirmed = new CountDownLatch(1);
    subsequentConcurrentCategoriesRequestEntered = new CountDownLatch(1);
    firstConcurrentCategoriesRequestRelease = new CountDownLatch(1);
    authenticationSwitchStarted = new CountDownLatch(1);
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.stop(0);
    }
    if (serverExecutor != null) {
      serverExecutor.shutdownNow();
    }
  }

  private static void record(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
    byte[] body = exchange.getRequestBody().readAllBytes();
    Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    exchange
        .getRequestHeaders()
        .forEach((name, values) -> headers.put(name, String.join(",", values)));
    requests.add(
        new RecordedRequest(
            exchange.getRequestMethod(),
            exchange.getRequestURI().getPath(),
            exchange.getRequestHeaders().getFirst("Authorization"),
            exchange.getRequestHeaders().getFirst("Content-Type"),
            exchange.getRequestHeaders().getFirst("Content-Length"),
            exchange.getRequestHeaders().getFirst("Transfer-Encoding"),
            headers,
            new String(body, StandardCharsets.UTF_8)));
  }

  private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
      throws IOException {
    byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      try (var out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    }
  }

  @Test
  @DisplayName("builder 只保存参数，不向服务端发请求")
  void builderDoesNotSendRequests() {
    KailashClient.builder(baseUrl, Credentials.password("user", "password"));

    assertThat(requests).isEmpty();
  }

  @Test
  @DisplayName("KailashClient 只公开带凭证的 builder，且不是 ApiClient 子类")
  void factoryExposesOnlyCredentialBuilderAndNoBasicAuth() throws Exception {
    List<Method> builderMethods =
        java.util.Arrays.stream(KailashClient.class.getMethods())
            .filter(method -> method.getName().equals("builder"))
            .toList();

    assertThat(builderMethods).hasSize(1);
    assertThat(builderMethods.get(0).getParameterTypes())
        .containsExactly(String.class, Credentials.class);
    assertThat(builderMethods.get(0).getReturnType()).isEqualTo(KailashClient.Builder.class);
    assertThat(ApiClient.class.isAssignableFrom(KailashClient.class)).isFalse();
    assertThat(KailashClient.Builder.class.getMethods())
        .extracting(Method::getName)
        .doesNotContain("basicAuth");
  }

  @Test
  @DisplayName("每个入库生成 API 都有接收 KailashClient 的构造器")
  void generatedApisAcceptKailashClient() throws Exception {
    List<String> apiClassNames =
        List.of(
            "AgentMetricsControllerApi",
            "AuditControllerApi",
            "AuthControllerApi",
            "CategoryControllerApi",
            "InstanceControllerApi",
            "ProbeControllerApi",
            "SlotControllerApi",
            "SlotListControllerApi",
            "SlotStatsControllerApi",
            "SnapshotControllerApi",
            "TenantControllerApi",
            "UsageControllerApi",
            "UserControllerApi");
    for (String className : apiClassNames) {
      Class<?> apiType = Class.forName("com.wxcount.kailash.client.api." + className);
      assertThat(apiType.getConstructors())
          .as("%s should accept KailashClient", className)
          .anySatisfy(
              constructor ->
                  assertThat(constructor.getParameterTypes()).containsExactly(KailashClient.class));
    }
  }

  @Test
  @DisplayName("password 凭证：build 先登录一次，之后业务请求带 Bearer，不带 Basic")
  void passwordBuildLogsInThenBusinessRequestsUseBearer() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build()) {
      new CategoryControllerApi(client).listCategories();
    }

    assertThat(requests).hasSize(2);
    RecordedRequest login = requests.get(0);
    assertThat(login.method()).isEqualTo("POST");
    assertThat(login.path()).isEqualTo("/api/auth/login");
    assertThat(login.body()).contains("\"username\":\"user\"", "\"password\":\"password\"");
    RecordedRequest business = requests.get(1);
    assertThat(business.path()).isEqualTo("/api/categories");
    assertThat(business.authorization()).isEqualTo("Bearer tok-1");
    assertThat(requests)
        .noneMatch(r -> r.authorization() != null && r.authorization().startsWith("Basic "));
  }

  @Test
  @DisplayName("登录响应缺 token：build 抛 InternalErrorException")
  void missingTokenFailsBuild() {
    loginMode.set("missing");

    assertThatThrownBy(
            () -> KailashClient.builder(baseUrl, Credentials.password("user", "password")).build())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash login response missing token");
  }

  @Test
  @DisplayName("登录 401：build 原样抛 UnauthorizedException")
  void unauthorizedLoginFailsBuild() {
    loginMode.set("unauthorized");

    assertThatThrownBy(
            () -> KailashClient.builder(baseUrl, Credentials.password("user", "password")).build())
        .isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName("token 凭证：不登录，业务请求带给定 Bearer")
  void tokenCredentialsSkipLoginAndUseGivenBearer() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-9")).build()) {
      new CategoryControllerApi(client).listCategories();
    }

    assertThat(requests).hasSize(1);
    assertThat(requests.get(0).path()).isEqualTo("/api/categories");
    assertThat(requests.get(0).authorization()).isEqualTo("Bearer tok-9");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t\n"})
  @DisplayName("null、空或空白 token：构建失败且不发请求")
  void invalidTokenCredentialsFailBuildWithoutRequests(String token) {
    assertThatThrownBy(() -> KailashClient.builder(baseUrl, Credentials.token(token)).build())
        .isInstanceOfSatisfying(
            BadRequestException.class,
            error -> assertThat(error.getErrorCode()).isEqualTo(SystemErrorCode.INVALID_ARGUMENT))
        .hasMessageContaining("token");

    assertThat(requests).isEmpty();
  }

  @Test
  @DisplayName("none 凭证：不登录，业务请求不带 Authorization")
  void noneCredentialsSkipLoginAndSendNoAuthorization() throws Exception {
    try (KailashClient client = KailashClient.builder(baseUrl, Credentials.none()).build()) {
      new CategoryControllerApi(client).listCategories();
    }

    assertThat(requests).hasSize(1);
    assertThat(requests.get(0).authorization()).isNull();
  }

  @Test
  @DisplayName("ClientFactory RuntimeException 关闭底层 client，保留原异常与 suppressed")
  void factoryRuntimeFailureClosesHttpClient() throws IOException {
    assertFactoryFailureClosesHttpClient(
        new IllegalStateException("factory failed"), new IOException("close failed"));
  }

  @Test
  @DisplayName("ClientFactory Error 关闭底层 client，保留原异常与 suppressed")
  void factoryErrorClosesHttpClient() throws IOException {
    assertFactoryFailureClosesHttpClient(
        new AssertionError("factory failed"), new IOException("close failed"));
  }

  private static void assertFactoryFailureClosesHttpClient(
      Throwable failure, IOException closeFailure) throws IOException {
    HttpClientBuilder httpBuilder = mock(HttpClientBuilder.class);
    CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
    CloseableHttpClient shellHttpClient = mock(CloseableHttpClient.class);
    Credentials credentials = mock(Credentials.class);
    when(httpBuilder.setDefaultRequestConfig(any(RequestConfig.class))).thenReturn(httpBuilder);
    when(httpBuilder.build()).thenReturn(httpClient, shellHttpClient);
    when(credentials.kind()).thenThrow(failure);
    doThrow(closeFailure).when(httpClient).close();

    try (MockedStatic<HttpClients> httpClients = mockStatic(HttpClients.class)) {
      httpClients.when(HttpClients::custom).thenReturn(httpBuilder);
      assertThatThrownBy(() -> KailashClient.builder(baseUrl, credentials).build())
          .isSameAs(failure);
    }
    verify(httpClient).close();
    assertThat(failure.getSuppressed()).containsExactly(closeFailure);
  }

  @Test
  @DisplayName("ClientFactory 关闭 shell 失败时关闭底层 client 并保留 IOException")
  void factoryShellCloseFailureClosesHttpClient() throws IOException {
    HttpClientBuilder httpBuilder = mock(HttpClientBuilder.class);
    CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
    ApiClient.Builder shellBuilder = mock(ApiClient.Builder.class);
    ApiClient shell = mock(ApiClient.class);
    IOException closeFailure = new IOException("shell close failed");
    when(httpBuilder.setDefaultRequestConfig(any(RequestConfig.class))).thenReturn(httpBuilder);
    when(httpBuilder.build()).thenReturn(httpClient);
    when(shellBuilder.baseUrl(baseUrl)).thenReturn(shellBuilder);
    when(shellBuilder.timeout(any(Timeout.class))).thenReturn(shellBuilder);
    when(shellBuilder.serializer(any(HttpMessageSerializer.class))).thenReturn(shellBuilder);
    when(shellBuilder.build()).thenReturn(shell);
    doThrow(closeFailure).when(shell).close();

    try (MockedStatic<HttpClients> httpClients = mockStatic(HttpClients.class);
        MockedStatic<ApiClient> apiClients = mockStatic(ApiClient.class)) {
      httpClients.when(HttpClients::custom).thenReturn(httpBuilder);
      apiClients.when(ApiClient::builder).thenReturn(shellBuilder);

      assertThatThrownBy(() -> KailashClient.builder(baseUrl, Credentials.token("tok-1")).build())
          .isInstanceOf(InternalErrorException.class)
          .hasCause(closeFailure);
    }
    verify(httpClient).close();
  }

  @Test
  @DisplayName("ClientFactory 成功时只移交资源，client 重复 close 只关闭底层一次")
  void factorySuccessClosesHttpClientOnlyOnce() throws Exception {
    HttpClientBuilder httpBuilder = mock(HttpClientBuilder.class);
    CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
    CloseableHttpClient shellHttpClient = mock(CloseableHttpClient.class);
    when(httpBuilder.setDefaultRequestConfig(any(RequestConfig.class))).thenReturn(httpBuilder);
    when(httpBuilder.build()).thenReturn(httpClient, shellHttpClient);

    try (MockedStatic<HttpClients> httpClients = mockStatic(HttpClients.class)) {
      httpClients.when(HttpClients::custom).thenReturn(httpBuilder);
      KailashClient client = KailashClient.builder(baseUrl, Credentials.token("tok-1")).build();
      verify(httpClient, org.mockito.Mockito.never()).close();
      client.close();
      client.close();
    }
    verify(httpClient, org.mockito.Mockito.times(1)).close();
  }

  @Test
  @DisplayName("生成 API 的 KailashClient 构造重载都委托同一稳定传输层")
  void generatedApiConstructorsDelegateToStableTransport() {
    KailashClient client = mock(KailashClient.class);
    when(client.apiClient()).thenReturn(mock(ApiClient.class));

    new AgentMetricsControllerApi(client);
    new AuditControllerApi(client);
    new AuthControllerApi(client);
    new InstanceControllerApi(client);
    new ProbeControllerApi(client);
    new SlotListControllerApi(client);
    new SlotStatsControllerApi(client);
    new TenantControllerApi(client);
    new UsageControllerApi(client);
    new UserControllerApi(client);

    verify(client, org.mockito.Mockito.times(10)).apiClient();
  }

  @Test
  @DisplayName("空凭证：builder 调用即抛 NullPointerException")
  void nullCredentialsRejected() {
    assertThatThrownBy(() -> KailashClient.builder(baseUrl, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("credentials");
  }

  @Test
  @DisplayName("timeout 对业务请求真实生效")
  void timeoutIsAppliedToBusinessRequests() throws Exception {
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1"))
            .timeout(Timeout.ofMilliseconds(300))
            .build();
    long started = System.nanoTime();
    try {
      assertThatThrownBy(() -> client.exchange().get("/api/slow", String.class))
          .isInstanceOf(ClientException.class);
      assertThat(System.nanoTime() - started).isLessThan(Duration.ofSeconds(1).toNanos());
      assertThat(slowEntered.getCount()).isZero();
    } finally {
      slowRelease.countDown();
      client.close();
    }
  }

  @Test
  @DisplayName("复用同一 SlotControllerApi：logout 后匿名 acquire/release，login 后带新 Bearer")
  void reusedSlotApiTracksLogoutAndLogin() throws Exception {
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build();
    try {
      SlotControllerApi slots = new SlotControllerApi(client);
      slots.acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));

      client.logout();
      slots.acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));
      slots.release("kg_ab12cd34");

      client.login("user", "password");
      slots.acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));

      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly(
              "/api/auth/login",
              "/api/slots",
              "/api/auth/logout",
              "/api/slots",
              "/api/slots/kg_ab12cd34",
              "/api/auth/login",
              "/api/slots");
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests.get(2).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests.get(3).authorization()).isNull();
      assertThat(requests.get(4).authorization()).isNull();
      assertThat(requests.get(6).authorization()).isEqualTo("Bearer tok-2");
      assertThat(requests)
          .filteredOn(r -> r.path().equals("/api/auth/login"))
          .allMatch(r -> r.authorization() == null);
      assertThat(requests)
          .noneMatch(r -> r.authorization() != null && r.authorization().startsWith("Basic "));
    } finally {
      client.close();
    }
  }

  @Test
  @DisplayName("保留下来的 HttpExchange 跨 logout/login 仍可请求，且传输对象不变")
  void retainedExchangeSurvivesAuthenticationChanges() throws Exception {
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build();
    try {
      HttpExchange retained = client.exchange();
      assertThat(retained.get("/api/categories", List.class)).isEmpty();

      client.logout();
      assertThat(retained.get("/api/categories", List.class)).isEmpty();
      assertThat(client.exchange()).isSameAs(retained);
      assertThat(requests.get(requests.size() - 1).authorization()).isNull();

      client.login("user", "password");
      assertThat(retained.get("/api/categories", List.class)).isEmpty();
      assertThat(client.exchange()).isSameAs(retained);
      assertThat(requests.get(requests.size() - 1).authorization()).isEqualTo("Bearer tok-2");
    } finally {
      client.close();
    }
  }

  @Test
  @DisplayName("多个线程复用同一 API 并发请求，同时另一线程反复 logout/login")
  void concurrentRequestsSurviveAuthenticationSwitches() throws Exception {
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build();
    CategoryControllerApi categories = new CategoryControllerApi(client);
    int requestWorkers = 6;
    ExecutorService executor = Executors.newFixedThreadPool(requestWorkers + 1);
    CountDownLatch start = new CountDownLatch(1);
    CountDownLatch switchesDone = new CountDownLatch(1);
    List<Future<?>> futures = new ArrayList<>();
    blockFirstConcurrentCategoriesRequest.set(true);
    try {
      for (int i = 0; i < requestWorkers; i++) {
        futures.add(
            executor.submit(
                () -> {
                  assertThat(start.await(5, TimeUnit.SECONDS)).as("请求线程应在超时内收到开始信号").isTrue();
                  while (switchesDone.getCount() > 0) {
                    categories.listCategories();
                  }
                  return null;
                }));
      }
      futures.add(
          executor.submit(
              () -> {
                assertThat(start.await(5, TimeUnit.SECONDS)).as("认证切换线程应在超时内收到开始信号").isTrue();
                try {
                  assertThat(firstConcurrentCategoriesRequestEntered.await(5, TimeUnit.SECONDS))
                      .as("首个 categories 请求应在认证切换前进入服务端 handler")
                      .isTrue();
                  firstConcurrentCategoriesRequestConfirmed.countDown();
                  for (int i = 0; i < 20; i++) {
                    client.logout();
                    client.login("user", "password");
                  }
                } finally {
                  switchesDone.countDown();
                }
                return null;
              }));
      start.countDown();
      assertThat(firstConcurrentCategoriesRequestEntered.await(5, TimeUnit.SECONDS))
          .as("首个 categories 请求应在超时内进入服务端 handler")
          .isTrue();
      assertThat(firstConcurrentCategoriesRequestConfirmed.await(5, TimeUnit.SECONDS))
          .as("认证切换线程应在超时内确认首个 categories 请求已进入")
          .isTrue();
      assertThat(authenticationSwitchStarted.await(5, TimeUnit.SECONDS))
          .as("认证切换应在首个 categories 请求进入后开始")
          .isTrue();
      assertThat(subsequentConcurrentCategoriesRequestEntered.await(5, TimeUnit.SECONDS))
          .as("首个 categories 请求等待响应时，后续请求应仍能进入服务端 handler")
          .isTrue();
      firstConcurrentCategoriesRequestRelease.countDown();
      for (Future<?> future : futures) {
        future.get(15, TimeUnit.SECONDS);
      }

      assertThat(loginCount.get()).isEqualTo(21);
      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsSubsequence("/api/auth/login", "/api/categories", "/api/auth/logout");
      assertThat(requests)
          .filteredOn(r -> r.path().equals("/api/categories"))
          .isNotEmpty()
          .allMatch(r -> r.authorization() == null || r.authorization().matches("Bearer tok-\\d+"));
      assertThat(requests)
          .noneMatch(r -> r.authorization() != null && r.authorization().startsWith("Basic "));
    } finally {
      switchesDone.countDown();
      firstConcurrentCategoriesRequestRelease.countDown();
      executor.shutdownNow();
      client.close();
    }
  }

  @Test
  @DisplayName("显式 login 401 保留已有 tok-1，后续请求仍带旧 Bearer")
  void failedExplicitLoginKeepsPreviousToken() throws Exception {
    loginMode.set("unauthorized");
    KailashClient client = KailashClient.builder(baseUrl, Credentials.token("tok-1")).build();
    try {
      CategoryControllerApi categories = new CategoryControllerApi(client);
      assertThatThrownBy(() -> client.login("user", "wrong-password"))
          .isInstanceOf(UnauthorizedException.class);

      categories.listCategories();

      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/auth/login", "/api/categories");
      assertThat(requests.get(0).authorization()).isNull();
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
    } finally {
      client.close();
    }
  }

  @Test
  @DisplayName("服务端阻塞已收 Bearer 的请求，logout/login 在释放前完成且请求成功")
  void authenticationSwitchOverlapsInFlightAuthenticatedRequest() throws Exception {
    blockAuthenticatedRequest.set(true);
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build();
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      CategoryControllerApi categories = new CategoryControllerApi(client);
      Future<?> inFlight = executor.submit(categories::listCategories);
      assertThat(authenticatedRequestEntered.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(requests.get(requests.size() - 1).authorization()).isEqualTo("Bearer tok-1");

      client.logout();
      client.login("user", "password");
      authenticatedRequestRelease.countDown();
      inFlight.get(5, TimeUnit.SECONDS);

      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly(
              "/api/auth/login", "/api/categories", "/api/auth/logout", "/api/auth/login");
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests.get(2).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests.get(3).authorization()).isNull();
    } finally {
      authenticatedRequestRelease.countDown();
      executor.shutdownNow();
      client.close();
    }
  }

  @Test
  @DisplayName("logout 端点失败后仍清认证头，复用 API 可匿名请求")
  void logoutFailureStillClearsAuthorization() throws Exception {
    logoutMode.set("error");
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build();
    try {
      CategoryControllerApi categories = new CategoryControllerApi(client);
      assertThatThrownBy(client::logout).isInstanceOf(UnauthorizedException.class);

      categories.listCategories();

      assertThat(requests.get(requests.size() - 1).path()).isEqualTo("/api/categories");
      assertThat(requests.get(requests.size() - 1).authorization()).isNull();
    } finally {
      client.close();
    }
  }

  @Test
  @DisplayName("默认头里的 Authorization 不论大小写都不能覆盖凭证认证状态")
  void credentialsOwnAuthorizationHeader() throws Exception {
    KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-9"))
            .defaultHeader("authorization", "Basic stale")
            .build();
    try {
      CategoryControllerApi categories = new CategoryControllerApi(client);
      categories.listCategories();
      assertThat(requests.get(0).authorization()).isEqualTo("Bearer tok-9");

      client.logout();
      categories.listCategories();
      assertThat(requests.get(requests.size() - 1).authorization()).isNull();
    } finally {
      client.close();
    }
  }

  @Test
  @DisplayName("业务 401 原样抛出，不自动重登、不重放")
  void businessUnauthorizedIsNotRetried() throws Exception {
    categoriesMode.set("unauthorized");
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.password("user", "password")).build()) {
      assertThatThrownBy(() -> new CategoryControllerApi(client).listCategories())
          .isInstanceOf(UnauthorizedException.class);
    }

    assertThat(requests).hasSize(2);
    assertThat(loginCount.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("defaultHeader 注入口生效")
  void defaultHeaderIsApplied() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1"))
            .defaultHeader("X-Trace-Id", "trace-1")
            .build()) {
      new CategoryControllerApi(client).listCategories();
    }

    assertThat(requests).hasSize(1);
    assertThat(requests.get(0).authorization()).isEqualTo("Bearer tok-1");
    assertThat(requests.get(0).headers()).containsEntry("X-Trace-Id", "trace-1");
  }

  @Test
  @DisplayName("defaultHeader 拒绝 null 名称或值")
  void defaultHeaderRejectsNullNameOrValue() {
    assertThatThrownBy(
            () ->
                KailashClient.builder(baseUrl, Credentials.token("tok-1"))
                    .defaultHeader(null, "value"))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("name is required");
    assertThatThrownBy(
            () ->
                KailashClient.builder(baseUrl, Credentials.token("tok-1"))
                    .defaultHeader("X-Trace-Id", null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("value is required");
  }

  @Test
  @DisplayName("build 复制 defaultHeader 快照，后续 builder 修改不影响已创建 client")
  void buildSnapshotsDefaultHeaders() throws Exception {
    KailashClient.Builder builder =
        KailashClient.builder(baseUrl, Credentials.token("tok-1"))
            .defaultHeader("X-Trace-Id", "trace-1");
    try (KailashClient client = builder.build()) {
      builder.defaultHeader("X-Trace-Id", "trace-2").defaultHeader("X-Late", "late");
      new CategoryControllerApi(client).listCategories();
    }

    assertThat(requests).hasSize(1);
    assertThat(requests.get(0).headers()).containsEntry("X-Trace-Id", "trace-1");
    assertThat(requests.get(0).headers()).doesNotContainKey("X-Late");
  }

  @Test
  @DisplayName("withHeader 覆盖普通头、忽略 null，并拒绝写入 Authorization")
  void withHeaderHandlesOverrideNullAndAuthorization() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1")).build()) {
      Field field = KailashClient.class.getDeclaredField("headerProvider");
      field.setAccessible(true);
      HeaderProvider provider = (HeaderProvider) field.get(client);

      provider.withHeader("X-Trace-Id", "trace-1");
      provider.withHeader("x-trace-id", "trace-2");
      provider.withHeader("X-Trace-Id", null);
      provider.withHeader("authorization", "Basic stale");

      assertThat(provider.headers())
          .containsEntry("x-trace-id", "trace-2")
          .doesNotContainKey("authorization");
    }
  }

  @Test
  @DisplayName("errorMapper 注入口生效")
  void errorMapperIsApplied() throws Exception {
    RemoteErrorMapper mapper =
        (status, body, uri) ->
            new BadRequestException(SystemErrorCode.INVALID_ARGUMENT, "custom-mapper");
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1")).errorMapper(mapper).build()) {
      assertThatThrownBy(() -> client.exchange().get("/api/bad", String.class))
          .isInstanceOf(BadRequestException.class)
          .hasMessage("custom-mapper");
    }
  }

  @Test
  @DisplayName("默认 builder 反序列化含 connection 的 Slot 成功——文档链路不炸")
  void defaultBuilder_deserializesConnection() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1")).build()) {
      Slot slot =
          new SlotControllerApi(client)
              .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));

      assertThat(slot.slotId()).isEqualTo("kg_ab12cd34");
      assertThat(slot.connection()).isNotNull();
      assertThat(slot.connection().category()).isEqualTo("client-test");
      assertThat(slot.connection().host()).isEqualTo("10.0.0.5");
      assertThat(slot.connection().port()).isEqualTo(9200);
      assertThat(slot.urls()).containsEntry("http", "http://10.0.0.5:9200");
    }
  }

  @Test
  @DisplayName("密码夹具真实 HTTP：login → acquire → snapshot，业务请求全 Bearer")
  void passwordFixtureUsesBearerForEveryBusinessRequest() throws Exception {
    KailashSlot slot =
        KailashSlot.acquire(
            baseUrl,
            ClientTestSlotSpec.of("client-test"),
            Credentials.password("user", "password"));
    try {
      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/auth/login", "/api/slots", "/api/slots/kg_ab12cd34/snapshot");
      assertThat(requests.get(0).authorization()).isNull();
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests.get(2).authorization()).isEqualTo("Bearer tok-1");
      assertThat(requests)
          .noneMatch(r -> r.authorization() != null && r.authorization().startsWith("Basic "));
    } finally {
      slot.close();
    }

    assertThat(requests.get(3).path()).isEqualTo("/api/slots/kg_ab12cd34");
    assertThat(requests.get(3).authorization()).isEqualTo("Bearer tok-1");
  }

  @Test
  @DisplayName("token 夹具真实 HTTP：不 login，acquire/snapshot/release 带给定 Bearer")
  void tokenFixtureSkipsLoginAndUsesGivenBearer() throws Exception {
    KailashSlot slot =
        KailashSlot.acquire(
            baseUrl, ClientTestSlotSpec.of("client-test"), Credentials.token("tok-9"));
    try {
      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/slots", "/api/slots/kg_ab12cd34/snapshot");
      assertThat(requests).allMatch(r -> "Bearer tok-9".equals(r.authorization()));
      assertThat(requests).noneMatch(r -> r.path().equals("/api/auth/login"));
    } finally {
      slot.close();
    }

    assertThat(requests.get(2).path()).isEqualTo("/api/slots/kg_ab12cd34");
    assertThat(requests.get(2).authorization()).isEqualTo("Bearer tok-9");
  }

  @Test
  @DisplayName("none 夹具真实 HTTP：不 login，所有请求都无 Authorization")
  void noneFixtureSendsNoAuthorization() throws Exception {
    KailashSlot slot =
        KailashSlot.acquire(baseUrl, ClientTestSlotSpec.of("client-test"), Credentials.none());
    try {
      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/slots", "/api/slots/kg_ab12cd34/snapshot");
      assertThat(requests).allMatch(r -> r.authorization() == null);
      assertThat(requests).noneMatch(r -> r.path().equals("/api/auth/login"));
    } finally {
      slot.close();
    }

    assertThat(requests.get(2).path()).isEqualTo("/api/slots/kg_ab12cd34");
    assertThat(requests.get(2).authorization()).isNull();
  }

  @Test
  @DisplayName("夹具 beforeAll 真实 HTTP：先 login 再 acquire")
  void fixtureBeforeAllLogsInBeforeAcquire() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            baseUrl,
            ClientTestSlotSpec.of("client-test"),
            false,
            Credentials.password("user", "password"));
    try {
      extension.beforeAll(mock(ExtensionContext.class));

      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/auth/login", "/api/slots", "/api/slots/kg_ab12cd34/snapshot");
      assertThat(requests.get(0).authorization()).isNull();
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
      assertThat(loginCount.get()).isEqualTo(1);
    } finally {
      extension.afterAll(mock(ExtensionContext.class));
    }
  }

  @Test
  @DisplayName("夹具 acquireNow 真实 HTTP：先 login 再 acquire")
  void fixtureAcquireNowLogsInBeforeAcquire() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            baseUrl,
            ClientTestSlotSpec.of("client-test"),
            false,
            Credentials.password("user", "password"));
    try {
      extension.acquireNow();

      assertThat(requests)
          .extracting(RecordedRequest::path)
          .containsExactly("/api/auth/login", "/api/slots", "/api/slots/kg_ab12cd34/snapshot");
      assertThat(requests.get(0).authorization()).isNull();
      assertThat(requests.get(1).authorization()).isEqualTo("Bearer tok-1");
      assertThat(loginCount.get()).isEqualTo(1);
    } finally {
      extension.afterAll(mock(ExtensionContext.class));
    }
  }

  @Test
  @DisplayName("反向钉：裸 ApiClient.builder()（无 kailash serializer）仍硬抛——工厂存在的理由")
  void bareApiClientBuilder_stillThrows_whyTheFactoryExists() throws Exception {
    try (ApiClient apiClient = ApiClient.builder().baseUrl(baseUrl).build()) {
      assertThatThrownBy(
              () ->
                  new SlotControllerApi(apiClient)
                      .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test"))))
          .isInstanceOf(SystemException.class)
          .hasRootCauseInstanceOf(InvalidTypeIdException.class);
    }
  }

  @Test
  @DisplayName("acquire 请求带 Content-Length 且无 Transfer-Encoding（非 chunked，服务端拒绝 chunked 请求体，回 411）")
  void acquireRequestCarriesContentLength() throws Exception {
    try (KailashClient client =
        KailashClient.builder(baseUrl, Credentials.token("tok-1")).build()) {
      new SlotControllerApi(client)
          .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));
    }

    RecordedRequest request = requests.get(0);
    assertThat(request.transferEncoding())
        .as("acquire 请求不得是 chunked（服务端拒绝 chunked 请求体，回 411）")
        .isNull();
    assertThat(request.contentLength())
        .as("Content-Length 头应等于服务端实收请求体字节数")
        .isNotNull()
        .isEqualTo(String.valueOf(request.body().getBytes(StandardCharsets.UTF_8).length));
  }
}
