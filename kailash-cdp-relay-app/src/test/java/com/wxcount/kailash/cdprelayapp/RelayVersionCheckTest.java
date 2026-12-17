/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelayapp;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.cdprelay.remote.DataplaneClient;
import com.wxcount.kailash.cdprelay.remote.RelayRemoteProperties;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RelayVersionCheckTest {

  private static final String AGENT_TOKEN = "agent-token";

  @TempDir Path tempDir;

  private final AtomicInteger categoryRequests = new AtomicInteger();
  private final AtomicReference<String> authorization = new AtomicReference<>();
  private final List<URLClassLoader> sdkClassLoaders = new ArrayList<>();
  private HttpServer controlPlane;

  @AfterEach
  void stopControlPlane() throws IOException {
    if (controlPlane != null) {
      controlPlane.stop(0);
    }
    for (URLClassLoader loader : sdkClassLoaders) {
      loader.close();
    }
  }

  @Test
  void compatibleMajor_passesAndUsesAgentBearerToken() throws Exception {
    String baseUrl = serveCategories(categoryJson("1.2.3"));
    ClassLoader localSdk = sdkClassLoader("1.9.9");

    assertThatCode(() -> check(baseUrl, localSdk).run(null)).doesNotThrowAnyException();

    assertThat(categoryRequests).hasValue(1);
    assertThat(authorization).hasValue("Bearer " + AGENT_TOKEN);
  }

  @Test
  void majorMismatch_failsFastWithBothVersions() throws Exception {
    String baseUrl = serveCategories(categoryJson("2.0.0"));
    ClassLoader localSdk = sdkClassLoader("1.9.9");

    assertThatThrownBy(() -> check(baseUrl, localSdk).run(null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("2.0.0")
        .hasMessageContaining("1.9.9")
        .hasMessageContaining("incompatible");
  }

  @Test
  void explodedLocalSdk_skipsComparisonAfterReachabilityCheck() throws Exception {
    String baseUrl = serveCategories("[]");
    ClassLoader exploded = explodedClassLoader();

    assertThatCode(() -> check(baseUrl, exploded).run(null)).doesNotThrowAnyException();

    assertThat(categoryRequests).hasValue(1);
  }

  @Test
  void missingControlPlaneSdkVersion_failsFastWhenLocalSdkIsJar() throws Exception {
    String baseUrl = serveCategories("[]");
    ClassLoader localSdk = sdkClassLoader("1.0.0");

    assertThatThrownBy(() -> check(baseUrl, localSdk).run(null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no sdkVersion");
  }

  @Test
  void unreachableControlPlane_failsFastEvenWhenLocalSdkIsExploded() throws Exception {
    int unusedPort;
    try (ServerSocket socket = new ServerSocket()) {
      socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      unusedPort = socket.getLocalPort();
    }
    String baseUrl = "http://localhost:" + unusedPort;
    ClassLoader exploded = explodedClassLoader();

    assertThatThrownBy(() -> check(baseUrl, exploded).run(null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("failed to query control plane sdk version");
  }

  @Test
  void autowiredConstructorUsesActualSdkClassLoader() {
    RelayRemoteProperties properties = new RelayRemoteProperties();
    DataplaneClient dataplaneClient = mock(DataplaneClient.class);

    RelayVersionCheck check = new RelayVersionCheck(properties, dataplaneClient);

    assertThat(check)
        .hasFieldOrPropertyWithValue("properties", properties)
        .hasFieldOrPropertyWithValue("dataplaneClient", dataplaneClient)
        .hasFieldOrPropertyWithValue("localSdkClassLoader", SlotSpec.class.getClassLoader());
  }

  private RelayVersionCheck check(String baseUrl, ClassLoader localSdkClassLoader) {
    RelayRemoteProperties properties = new RelayRemoteProperties();
    properties.setControlPlaneUrl(baseUrl);
    properties.setControlPlaneToken(AGENT_TOKEN);

    properties.setControlPlaneTimeout(Duration.ofSeconds(2));
    DataplaneClient dataplaneClient =
        new DataplaneClient(baseUrl, AGENT_TOKEN, null, null, Duration.ofSeconds(2));
    return new RelayVersionCheck(properties, dataplaneClient, localSdkClassLoader);
  }

  private ClassLoader sdkClassLoader(String version) throws IOException {
    return isolatedClassLoader(sdkJar(version));
  }

  private ClassLoader explodedClassLoader() throws IOException {
    return isolatedClassLoader(tempDir.toUri().toURL());
  }

  private ClassLoader isolatedClassLoader(URL location) {
    URLClassLoader loader = new URLClassLoader(new URL[] {location}, null);
    sdkClassLoaders.add(loader);
    return loader;
  }

  private String serveCategories(String responseBody) throws IOException {
    controlPlane = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    controlPlane.createContext(
        "/api/categories",
        exchange -> {
          categoryRequests.incrementAndGet();
          authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          } finally {
            exchange.close();
          }
        });
    controlPlane.start();
    return "http://localhost:" + controlPlane.getAddress().getPort();
  }

  private URL sdkJar(String version) throws IOException {
    Path jar = tempDir.resolve("sdk-" + version + ".jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("META-INF/maven/com.wxcount/kailash-sdk/pom.properties"));
      out.write(("version=" + version + "\n").getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    return jar.toUri().toURL();
  }

  private static String categoryJson(String sdkVersion) {
    return "[{\"category\":\"chrome\",\"specType\":\"com.wxcount.kailash.plugin.chrome."
        + "ChromeSlotSpec\",\"supportedVersions\":[],\"sdkVersion\":\""
        + sdkVersion
        + "\",\"enabled\":true,\"instanceCount\":1,\"healthyCount\":1,"
        + "\"totalCapacity\":50,\"totalUsed\":0}]";
  }
}
