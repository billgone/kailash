/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.classic.methods.HttpDelete;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public final class HatchetAdminSession implements AutoCloseable {

  private static final String TENANTS_PATH = "/api/v1/tenants";
  private static final String MEMBERSHIPS_PATH = "/api/v1/users/memberships";
  private static final String LOGOUT_PATH = "/api/v1/users/logout";
  private static final String COOKIE_NAME = "hatchet";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private String cookie;

  private boolean closed;

  private final CloseableHttpClient http;
  private final String baseUrl;
  private final Supplier<String> relogin;

  HatchetAdminSession(
      CloseableHttpClient http, String baseUrl, String cookie, Supplier<String> relogin) {
    this.http = http;
    this.baseUrl = baseUrl;
    this.cookie = cookie;
    this.relogin = relogin;
  }

  public String createTenant(String slug, String name) {
    JsonNode body = postWithAuth(TENANTS_PATH, Map.of("name", name, "slug", slug));
    return body.at("/metadata/id").asText();
  }

  public Optional<HatchetAdminClient.TenantInfo> findTenantBySlug(String slug) {
    JsonNode body = getWithAuth(MEMBERSHIPS_PATH);
    for (JsonNode row : body.path("rows")) {
      JsonNode tenant = row.path("tenant");
      JsonNode slugNode = tenant.path("slug");
      if (!slugNode.isMissingNode() && slug.equals(slugNode.asText())) {
        return Optional.of(toTenantInfo(tenant));
      }
    }
    return Optional.empty();
  }

  public HatchetAdminClient.TenantInfo getTenant(String tenantId) {
    JsonNode body = getWithAuth(TENANTS_PATH + "/" + tenantId);
    return toTenantInfo(body);
  }

  public Optional<HatchetAdminClient.TenantInfo> findTenant(String tenantId) {
    try {
      return Optional.of(getTenant(tenantId));
    } catch (HatchetManagementException e) {
      if (e.isNotFound()) {
        return Optional.empty();
      }
      throw e;
    }
  }

  public JsonNode queueMetrics(String tenantId) {
    return getWithAuth(TENANTS_PATH + "/" + tenantId + "/step-run-queue-metrics");
  }

  public JsonNode taskStats(String tenantId) {
    return getWithAuth(TENANTS_PATH + "/" + tenantId + "/task-stats");
  }

  public void deleteRateLimit(String tenantId, String key) {
    deleteWithAuth(TENANTS_PATH + "/" + tenantId + "/rate-limits?key=" + urlEncode(key));
  }

  public void deleteTenant(String tenantId) {
    deleteWithAuth(TENANTS_PATH + "/" + tenantId);
  }

  public void cancelInFlightRuns(String tenantId) {
    postWithAuth(
        "/api/v1/stable/tenants/" + tenantId + "/tasks/cancel",
        Map.of(
            "filter",
            Map.of("since", Instant.EPOCH.toString(), "statuses", List.of("QUEUED", "RUNNING"))));
  }

  JsonNode postWithAuth(String path, Map<String, Object> payload) {
    return withAuth(path, () -> doPost(path, payload));
  }

  JsonNode getWithAuth(String path) {
    return withAuth(path, () -> doGet(path));
  }

  private JsonNode deleteWithAuth(String path) {
    return withAuth(path, () -> doDelete(path));
  }

  private JsonNode withAuth(String path, Supplier<JsonNode> action) {
    try {
      return action.get();
    } catch (HatchetUnauthorizedException e) {
      cookie = relogin.get();
      try {
        return action.get();
      } catch (HatchetUnauthorizedException e2) {
        throw new HatchetManagementException(
            "hatchet management plane session invalid and still 401 after re-login: " + path, e2);
      }
    }
  }

  private JsonNode doPost(String path, Map<String, Object> payload) {
    HttpPost req = new HttpPost(baseUrl + path);
    req.setEntity(
        new StringEntity(
            HatchetAdminClient.writeJson(MAPPER, payload), ContentType.APPLICATION_JSON));
    return executeAuthed(req, path);
  }

  private JsonNode doGet(String path) {
    return executeAuthed(new HttpGet(baseUrl + path), path);
  }

  private JsonNode doDelete(String path) {
    return executeAuthed(new HttpDelete(baseUrl + path), path);
  }

  private JsonNode executeAuthed(HttpUriRequestBase req, String path) {
    req.addHeader("Cookie", COOKIE_NAME + "=" + cookie);
    try {
      return http.execute(
          req,
          (ClassicHttpResponse resp) -> {
            int status = resp.getCode();
            if (status == 401) {
              throw new HatchetUnauthorizedException(
                  "hatchet management plane session invalid: status=401 path=" + path);
            }
            if (status == 400
                && TENANTS_PATH.equals(path)
                && HatchetAdminClient.isSlugConflict(resp)) {
              throw new TenantSlugConflictException(
                  "hatchet tenant slug conflict (half-way acquire retry with the same slotId): path="
                      + path);
            }
            if (status >= 400) {
              throw new HatchetManagementException(
                  "hatchet management plane call failed: status=" + status + " path=" + path,
                  status);
            }
            if (log.isDebugEnabled()) {
              log.debug("[hatchet-admin] {} ok: status={}", path, status);
            }
            return readJson(resp.getEntity());
          });
    } catch (IOException e) {
      throw new HatchetManagementException(
          "hatchet management plane call IO failed: path=" + path, e);
    }
  }

  String currentCookie() {
    return cookie;
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    HttpPost req = new HttpPost(baseUrl + LOGOUT_PATH);
    req.addHeader("Cookie", COOKIE_NAME + "=" + cookie);
    try {
      int status = http.execute(req, ClassicHttpResponse::getCode);
      logLogoutResult(status);
    } catch (Exception e) {
      log.warn(
          "[hatchet-admin] logout failed, the session row stays until the engine's expiry"
              + " cleanup: path="
              + LOGOUT_PATH,
          e);
    }
  }

  private static void logLogoutResult(int status) {
    if (status == 401 || status == 403) {
      log.info(
          "[hatchet-admin] logout skipped: the session is already invalid on the engine, no row"
              + " to delete: status={} path={}",
          status,
          LOGOUT_PATH);
    } else if (status >= 400) {
      log.warn(
          "[hatchet-admin] logout rejected, the session row stays until the engine's expiry"
              + " cleanup: status={} path={}",
          status,
          LOGOUT_PATH);
    } else if (log.isDebugEnabled()) {
      log.debug("[hatchet-admin] {} ok: status={}", LOGOUT_PATH, status);
    }
  }

  private static HatchetAdminClient.TenantInfo toTenantInfo(JsonNode body) {
    return new HatchetAdminClient.TenantInfo(
        body.at("/metadata/id").asText(), body.path("slug").asText(), body.path("name").asText());
  }

  private static JsonNode readJson(HttpEntity entity) {
    String body;
    try {
      body = HatchetAdminClient.readBody(entity);
    } catch (IOException e) {
      throw new HatchetManagementException("failed to read response body", e);
    }
    if (body.isBlank()) {
      return MAPPER.createObjectNode();
    }
    return MAPPER.readTree(body);
  }

  private static String urlEncode(String v) {
    return URLEncoder.encode(v, StandardCharsets.UTF_8);
  }
}
