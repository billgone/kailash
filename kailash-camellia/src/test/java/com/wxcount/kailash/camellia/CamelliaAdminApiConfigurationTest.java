/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import com.netease.nim.camellia.redis.proxy.admin.AdminApiServer;
import com.netease.nim.camellia.redis.proxy.admin.AdminRouteConfProvider;
import com.netease.nim.camellia.redis.proxy.admin.RouteStore;
import com.netease.nim.camellia.redis.proxy.springboot.CamelliaRedisProxyProperties;
import java.io.IOException;
import java.net.BindException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class CamelliaAdminApiConfigurationTest {

  private static final String API_KEY = "ut-admin-api-key";

  private final CamelliaAdminApiConfiguration config = new CamelliaAdminApiConfiguration();

  private static CamelliaRedisProxyProperties properties(Map<String, String> configMap) {
    CamelliaRedisProxyProperties properties = new CamelliaRedisProxyProperties();
    properties.setConfig(new HashMap<>(configMap));
    return properties;
  }

  private static Map<String, String> validConfig(Path storeDir) {
    Map<String, String> map = new HashMap<>();
    map.put("admin.port", "18081");
    map.put("admin.api.key", API_KEY);
    map.put("admin.route.store.dir", storeDir.toString());
    return map;
  }

  private static Environment environment(Map<String, String> envVars) {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(new SystemEnvironmentPropertySource("ut-system-env", new HashMap<>(envVars)));
    return environment;
  }

  private static Environment noEnv() {
    return environment(Map.of());
  }

  @Test
  void routeStoreCreatesMissingDirectory(@TempDir Path base) throws IOException {
    Path storeDir = base.resolve("nested/routes");

    RouteStore store = config.routeStore(noEnv(), properties(validConfig(storeDir)));

    assertThat(store).isNotNull();
    assertThat(storeDir).isDirectory();
  }

  @Test
  void routeStoreFailsFastOnMissingStoreDirKey(@TempDir Path base) {
    Map<String, String> map = validConfig(base);
    map.remove("admin.route.store.dir");

    assertThatThrownBy(() -> config.routeStore(noEnv(), properties(map)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.route.store.dir");
  }

  @Test
  void envVarFeedsStoreDirWhenMapLacksIt(@TempDir Path base) {

    Map<String, String> map = validConfig(base);
    map.remove("admin.route.store.dir");
    Map<String, String> envVars =
        Map.of("CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_ROUTE_STORE_DIR", base.toString());

    assertThatCode(() -> config.routeStore(environment(envVars), properties(map)))
        .doesNotThrowAnyException();
  }

  @Test
  void adminRouteConfProviderLoadsPersistedRoutes(@TempDir Path base) throws IOException {

    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    store.save(
        "slot-ut-1",
        new RouteStore.StoredRoute("redis://127.0.0.1:6379", 3, "slot-ut-1", "p", "helper", "h"));

    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);

    assertThat(provider).isNotNull();
    assertThat(store.get("slot-ut-1")).isNotNull();
  }

  @Test
  void adminApiServerFailsFastOnMissingPortKey(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.remove("admin.port");

    assertThatThrownBy(() -> config.adminApiServer(noEnv(), properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.port");
  }

  @Test
  void adminApiServerFailsFastOnNonIntegerPort(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.put("admin.port", "not-a-port");

    assertThatThrownBy(() -> config.adminApiServer(noEnv(), properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not-a-port");
  }

  @Test
  void adminApiServerFailsFastOnBlankApiKey(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.put("admin.api.key", "  ");

    assertThatThrownBy(() -> config.adminApiServer(noEnv(), properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.api.key");
  }

  @Test
  void adminApiServerFailsFastOnMissingApiKey(@TempDir Path base) throws IOException {

    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.remove("admin.api.key");

    assertThatThrownBy(() -> config.adminApiServer(noEnv(), properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.api.key")
        .hasMessageContaining("CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_API_KEY");
  }

  @Test
  void envVarFeedsApiKeyWhenMapLacksIt(@TempDir Path base) throws Exception {

    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.remove("admin.api.key");
    Map<String, String> envVars = Map.of("CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_API_KEY", API_KEY);
    AtomicInteger port = new AtomicInteger();

    AdminApiServer server =
        startAdminApiServerWithRetry(
            () -> {
              port.set(reserveEphemeralPort());
              map.put("admin.port", String.valueOf(port.get()));
              return config.adminApiServer(environment(envVars), properties(map), store, provider);
            },
            5);
    try {

      assertThat(httpGet(port.get(), "wrong-key").statusCode()).isEqualTo(401);
      assertThat(httpGet(port.get(), API_KEY).statusCode()).isEqualTo(200);
    } finally {
      assertThatCode(server::stop).doesNotThrowAnyException();
    }
  }

  @Test
  void envVarOverridesMapApiKey(@TempDir Path base) throws Exception {

    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    Map<String, String> envVars =
        Map.of("CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_API_KEY", "env-api-key");
    AtomicInteger port = new AtomicInteger();

    AdminApiServer server =
        startAdminApiServerWithRetry(
            () -> {
              port.set(reserveEphemeralPort());
              map.put("admin.port", String.valueOf(port.get()));
              return config.adminApiServer(environment(envVars), properties(map), store, provider);
            },
            5);
    try {

      assertThat(httpGet(port.get(), API_KEY).statusCode()).isEqualTo(401);
      assertThat(httpGet(port.get(), "env-api-key").statusCode()).isEqualTo(200);
    } finally {
      assertThatCode(server::stop).doesNotThrowAnyException();
    }
  }

  @Test
  void adminApiServerServesAuthenticatedRouteList(@TempDir Path base) throws Exception {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    AtomicInteger port = new AtomicInteger();

    AdminApiServer server =
        startAdminApiServerWithRetry(
            () -> {
              port.set(reserveEphemeralPort());
              map.put("admin.port", String.valueOf(port.get()));
              return config.adminApiServer(noEnv(), properties(map), store, provider);
            },
            5);
    try {

      HttpResponse<String> unauthorized = httpGet(port.get(), "wrong-key");
      assertThat(unauthorized.statusCode()).isEqualTo(401);
      HttpResponse<String> authorized = httpGet(port.get(), API_KEY);
      assertThat(authorized.statusCode()).isEqualTo(200);
      assertThat(authorized.body()).isEqualTo("[]");
    } finally {
      assertThatCode(server::stop).doesNotThrowAnyException();
    }
  }

  @Test
  void adminApiServerStartOnOccupiedPortReportsBindCause(@TempDir Path base) throws Exception {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    try (ServerSocket occupied = new ServerSocket(0)) {
      Map<String, String> map = validConfig(base);
      map.put("admin.port", String.valueOf(occupied.getLocalPort()));
      AdminApiServer server = config.adminApiServer(noEnv(), properties(map), store, provider);

      assertThatThrownBy(server::start).isInstanceOf(BindException.class);
    }
  }

  @Test
  void startAdminApiServerWithRetry_retriesBindFailureThenSucceeds(@TempDir Path base)
      throws Exception {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    AtomicInteger attempts = new AtomicInteger();
    AtomicInteger successfulPort = new AtomicInteger();
    try (ServerSocket occupied = new ServerSocket(0)) {
      AdminApiServer server =
          startAdminApiServerWithRetry(
              () -> {
                int attempt = attempts.incrementAndGet();
                if (attempt == 1) {
                  map.put("admin.port", String.valueOf(occupied.getLocalPort()));
                } else {
                  map.put("admin.port", String.valueOf(reserveEphemeralPort()));
                }
                AdminApiServer candidate =
                    config.adminApiServer(noEnv(), properties(map), store, provider);
                successfulPort.set(Integer.parseInt(map.get("admin.port")));
                return candidate;
              },
              5);
      try {
        assertThat(attempts).hasValue(2);
        assertThat(httpGet(successfulPort.get(), API_KEY).statusCode()).isEqualTo(200);
      } finally {
        assertThatCode(server::stop).doesNotThrowAnyException();
      }
    }
  }

  @Test
  void startAdminApiServerWithRetry_exhaustsFiveBindFailuresAndKeepsLastCause(@TempDir Path base)
      throws Exception {
    RouteStore store = config.routeStore(noEnv(), properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    AtomicInteger factoryCalls = new AtomicInteger();
    AtomicInteger startCalls = new AtomicInteger();
    BindException[] failures = new BindException[5];
    for (int i = 0; i < failures.length; i++) {
      failures[i] = new BindException("occupied-attempt-" + (i + 1));
    }
    AdminApiServer alwaysOccupied =
        new AdminApiServer(18081, API_KEY, store, provider) {
          @Override
          public void start() {
            startCalls.incrementAndGet();
            CamelliaAdminApiConfigurationTest.<RuntimeException>throwUnchecked(
                failures[startCalls.get() - 1]);
          }
        };

    Throwable error =
        catchThrowable(
            () ->
                startAdminApiServerWithRetry(
                    () -> {
                      factoryCalls.incrementAndGet();
                      return alwaysOccupied;
                    },
                    5));

    assertThat(error)
        .isInstanceOf(AssertionError.class)
        .hasMessage("admin port remained occupied")
        .hasCause(failures[4]);
    assertThat(factoryCalls).hasValue(5);
    assertThat(startCalls).hasValue(5);
  }

  @Test
  void startAdminApiServerWithRetry_doesNotRetryNonBindFailure(@TempDir Path base) {
    RouteStore store;
    try {
      store = config.routeStore(noEnv(), properties(validConfig(base)));
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    AtomicInteger attempts = new AtomicInteger();
    AdminApiServer broken =
        new AdminApiServer(18081, API_KEY, store, provider) {
          @Override
          public void start() {
            throw new IllegalStateException("non-bind startup failure");
          }
        };

    assertThatThrownBy(
            () ->
                startAdminApiServerWithRetry(
                    () -> {
                      attempts.incrementAndGet();
                      return broken;
                    },
                    5))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("non-bind startup failure");
    assertThat(attempts).hasValue(1);
  }

  @SuppressWarnings("unchecked")
  private static <T extends Throwable> void throwUnchecked(Throwable failure) throws T {
    throw (T) failure;
  }

  @FunctionalInterface
  private interface AdminApiServerFactory {
    AdminApiServer create() throws Exception;
  }

  private AdminApiServer startAdminApiServerWithRetry(
      AdminApiServerFactory factory, int maxAttempts) throws Exception {
    Exception lastBindFailure = null;
    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
      AdminApiServer server = factory.create();
      try {
        server.start();
        return server;
      } catch (Exception e) {

        if (!(e instanceof BindException)) {
          throw e;
        }
        lastBindFailure = e;
        System.out.printf(
            "[admin-api-test] port occupied, attempt %d/%d, cause=%s%n",
            attempt, maxAttempts, e.getMessage());
      }
    }
    throw new AssertionError("admin port remained occupied", lastBindFailure);
  }

  private static int reserveEphemeralPort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static HttpResponse<String> httpGet(int port, String apiKey) throws Exception {
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/routes"))
            .timeout(Duration.ofSeconds(5))
            .header("X-Admin-API-Key", apiKey)
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void applicationYaml_hasNoDefaultAdminApiKey() throws IOException {

    String yaml =
        new String(
            java.util.Objects.requireNonNull(getClass().getResourceAsStream("/application.yml"))
                .readAllBytes(),
            java.nio.charset.StandardCharsets.UTF_8);
    boolean hasKeyLine =
        yaml.lines()
            .map(String::trim)
            .filter(line -> !line.startsWith("#"))
            .anyMatch(line -> line.startsWith("admin.api.key:"));
    assertThat(hasKeyLine)
        .as("application.yml must not carry a default admin.api.key (M6)")
        .isFalse();
  }
}
