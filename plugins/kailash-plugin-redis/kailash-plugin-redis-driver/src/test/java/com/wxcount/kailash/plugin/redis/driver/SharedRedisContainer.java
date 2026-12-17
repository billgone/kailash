/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis.driver;

import com.wxcount.common.it.ItInfraImages;
import java.security.SecureRandom;
import java.util.Base64;
import lombok.extern.slf4j.Slf4j;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@Slf4j
public final class SharedRedisContainer {

  public static final int REDIS_PORT = 6379;

  private static final String REDIS_PASSWORD = generatePassword();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private static volatile SharedRedisContainer instance;

  private final GenericContainer<?> container;

  private SharedRedisContainer() {
    String image = ItInfraImages.redis();

    this.container =
        new GenericContainer<>(DockerImageName.parse(image))
            .withExposedPorts(REDIS_PORT)
            .withCommand("redis-server", "--requirepass", REDIS_PASSWORD);
  }

  private static String generatePassword() {
    byte[] raw = new byte[24];
    new SecureRandom().nextBytes(raw);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public static SharedRedisContainer getInstance() {
    if (instance == null) {
      synchronized (SharedRedisContainer.class) {
        if (instance == null) {
          instance = new SharedRedisContainer();
        }
      }
    }
    return instance;
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void start() {
    if (container.isRunning()) {
      return;
    }
    log.info("[shared-redis] starting Redis container, image={}", ItInfraImages.redis());
    synchronized (SharedRedisContainer.class) {
      if (container.isRunning()) {
        return;
      }
      container.start();
    }

    log.info(
        "[shared-redis] started (requirepass enabled), endpoint={}:{}",
        container.getHost(),
        container.getMappedPort(REDIS_PORT));
  }

  public String getRedisUrl() {
    return "redis://:"
        + REDIS_PASSWORD
        + "@"
        + container.getHost()
        + ":"
        + container.getMappedPort(REDIS_PORT);
  }

  public String getPassword() {
    return REDIS_PASSWORD;
  }

  public String getHost() {
    return container.getHost();
  }

  public int getPort() {
    return container.getMappedPort(REDIS_PORT);
  }
}
