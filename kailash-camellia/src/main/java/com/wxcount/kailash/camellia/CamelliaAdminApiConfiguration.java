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
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
public class CamelliaAdminApiConfiguration {

  @Bean
  RouteStore routeStore(Environment environment, CamelliaRedisProxyProperties properties)
      throws IOException {
    Path dir =
        Path.of(
            resolveConfig(
                environment,
                properties,
                "admin.route.store.dir",
                "CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_ROUTE_STORE_DIR"));
    Files.createDirectories(dir);
    return new RouteStore(dir);
  }

  @Bean
  AdminRouteConfProvider adminRouteConfProvider(RouteStore routeStore) {
    return new AdminRouteConfProvider(routeStore);
  }

  @Bean(initMethod = "start", destroyMethod = "stop")
  AdminApiServer adminApiServer(
      Environment environment,
      CamelliaRedisProxyProperties properties,
      RouteStore routeStore,
      AdminRouteConfProvider provider) {
    int port = parsePort(environment, properties);
    String apiKey =
        resolveConfig(
            environment, properties, "admin.api.key", "CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_API_KEY");
    return new AdminApiServer(port, apiKey, routeStore, provider);
  }

  private static String resolveConfig(
      Environment environment, CamelliaRedisProxyProperties properties, String key, String envKey) {
    String fullKey = "camellia-redis-proxy.config." + key;
    String value = environment.getProperty(fullKey);
    if (value == null || value.isBlank()) {
      value = properties.getConfig().get(key);
    }
    if (value == null || value.isBlank()) {
      throw camelliaConfigError(
          fullKey + " is required for the admin API assembly (set env " + envKey + ")");
    }
    return value.trim();
  }

  private static int parsePort(Environment environment, CamelliaRedisProxyProperties properties) {
    String raw =
        resolveConfig(
            environment, properties, "admin.port", "CAMELLIA_REDIS_PROXY_CONFIG_ADMIN_PORT");
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException e) {
      throw camelliaConfigError(
          "camellia-redis-proxy.config.admin.port is not a decimal integer: " + raw, e);
    }
  }

  private static IllegalStateException camelliaConfigError(String message) {
    return new IllegalStateException(message);
  }

  private static IllegalStateException camelliaConfigError(String message, Throwable cause) {
    return new IllegalStateException(message, cause);
  }
}
