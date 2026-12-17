/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@ConditionalOnProperty(name = "kailash.auth.mode", havingValue = "external")
public class RemoteUserDirectory {

  static final Duration CACHE_TTL = Duration.ofMinutes(5);

  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

  static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

  private static final TypeReference<List<DirectoryUser>> DIRECTORY_LIST_TYPE =
      new TypeReference<>() {};

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final int FAILURE_BODY_SNIPPET_MAX = 200;

  private final AuthProperties.External config;

  private final Clock clock;

  private final HttpClient httpClient;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile CachedSnapshot cache;

  private record CachedSnapshot(DirectorySnapshot snapshot, Instant expiresAt) {}

  @org.springframework.beans.factory.annotation.Autowired
  public RemoteUserDirectory(AuthProperties authProperties) {
    this(authProperties, Clock.systemUTC());
  }

  RemoteUserDirectory(AuthProperties authProperties, Clock clock) {
    this.config = authProperties.getExternal();
    this.clock = clock;

    try {
      URI.create(config.getIamBaseUrl()).toURL();
    } catch (IllegalArgumentException | MalformedURLException e) {

      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.auth.external.iam-base-url is not a valid URL: " + config.getIamBaseUrl(),
          e);
    }
    this.httpClient =
        HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record DirectoryUser(
      String id, String username, String displayName, String status, List<String> roles) {}

  public record DirectorySnapshot(List<DirectoryUser> users) {

    public List<DirectoryUser> list() {
      return users;
    }

    public Map<String, DirectoryUser> byIds(Collection<String> ids) {
      return users.stream()
          .filter(u -> ids.contains(u.id()))
          .collect(Collectors.toMap(DirectoryUser::id, u -> u));
    }

    public Optional<DirectoryUser> byUsername(String username) {
      return users.stream().filter(u -> u.username().equals(username)).findFirst();
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public Optional<DirectorySnapshot> current() {
    CachedSnapshot cached = cache;
    if (cached != null && clock.instant().isBefore(cached.expiresAt())) {
      return Optional.of(cached.snapshot());
    }
    synchronized (this) {
      cached = cache;
      if (cached != null && clock.instant().isBefore(cached.expiresAt())) {
        return Optional.of(cached.snapshot());
      }
      return fetch();
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public Optional<DirectorySnapshot> currentFresh(DirectorySnapshot staleSnapshot) {
    synchronized (this) {
      CachedSnapshot cached = cache;
      if (cached != null
          && !cached.snapshot().equals(staleSnapshot)
          && clock.instant().isBefore(cached.expiresAt())) {
        return Optional.of(cached.snapshot());
      }
      return fetch();
    }
  }

  private Optional<DirectorySnapshot> fetch() {
    String url = directoryUrl();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(READ_TIMEOUT)
            .header("Authorization", "Bearer " + config.getIamToken())
            .header("Accept", "application/json")
            .GET()
            .build();
    HttpResponse<String> response;
    try {
      response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      log.warn(
          "[user-directory] wxcount-iam directory unreachable: url={}, reason={}",
          url,
          e.toString());
      return Optional.empty();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("[user-directory] directory fetch interrupted: url={}", url);
      return Optional.empty();
    }
    if (response.statusCode() != 200) {

      log.warn(
          "[user-directory] directory fetch returned non-200: url={}, status={}, body={}",
          url,
          response.statusCode(),
          snippet(response.body()));
      return Optional.empty();
    }
    List<DirectoryUser> users;
    try {
      users = JSON.readValue(response.body(), DIRECTORY_LIST_TYPE);
    } catch (JacksonException e) {
      log.warn(
          "[user-directory] directory response parse failed: url={}, reason={}",
          url,
          e.getMessage());
      return Optional.empty();
    }
    if (users == null
        || users.stream()
            .anyMatch(user -> user == null || user.id() == null || user.id().isBlank())) {
      log.warn(
          "[user-directory] directory response has no user list or an entry without id: url={}, entryCount={}",
          url,
          users == null ? "null" : users.size());
      return Optional.empty();
    }
    DirectorySnapshot snapshot = new DirectorySnapshot(List.copyOf(users));
    this.cache = new CachedSnapshot(snapshot, clock.instant().plus(CACHE_TTL));
    log.info("[user-directory] directory snapshot refreshed: users={}, url={}", users.size(), url);
    return Optional.of(snapshot);
  }

  private String directoryUrl() {
    return config.getIamBaseUrl()
        + "/api/iam/tenants/"
        + URLEncoder.encode(config.getIamTenantCode(), StandardCharsets.UTF_8)
        + "/users";
  }

  private static String snippet(String body) {
    return body.length() > FAILURE_BODY_SNIPPET_MAX
        ? body.substring(0, FAILURE_BODY_SNIPPET_MAX) + "...(truncated)"
        : body;
  }

  public UserRole kailashRoleOf(DirectoryUser user) {
    return ExternalRoleMapper.mapRole(
        user.roles(),
        user.id(),
        config.getRootRoles(),
        config.getAgentRoles(),
        config.getAgentUsers());
  }
}
