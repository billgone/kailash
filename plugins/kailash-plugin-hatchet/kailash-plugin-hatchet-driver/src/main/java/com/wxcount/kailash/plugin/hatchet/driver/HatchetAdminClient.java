/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public final class HatchetAdminClient implements AutoCloseable {

  public record TenantInfo(String id, String slug, String name) {}

  public record TokenInfo(String id, String name) {}

  public record MintedToken(String token, String tokenId) {}

  private static final String LOGIN_PATH = "/api/v1/users/login";
  private static final String TENANTS_PATH = "/api/v1/tenants";
  private static final String API_TOKENS_PATH = "/api/v1/api-tokens";
  private static final String COOKIE_NAME = "hatchet";

  private final String adminEmail;
  private final String adminPassword;
  private final CloseableHttpClient http;
  private final ObjectMapper mapper = new ObjectMapper();
  private final String baseUrl;

  public HatchetAdminClient(
      String managementUrl, SlotCredentials adminCredentials, CloseableHttpClient http) {
    this.adminEmail = adminCredentials.username();
    this.adminPassword = adminCredentials.password();
    this.http = http;
    String url = managementUrl;
    this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  public static HatchetAdminClient create(String managementUrl, SlotCredentials adminCredentials) {
    return new HatchetAdminClient(managementUrl, adminCredentials, newHttpClient());
  }

  public static HatchetAdminClient createProbe(
      String managementUrl, SlotCredentials adminCredentials) {
    return new HatchetAdminClient(managementUrl, adminCredentials, newProbeHttpClient());
  }

  static CloseableHttpClient newHttpClient() {
    return HttpClients.custom()

        .disableCookieManagement()
        .setDefaultRequestConfig(
            RequestConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(5))

                .setResponseTimeout(Timeout.ofSeconds(30))
                .build())
        .build();
  }

  static CloseableHttpClient newProbeHttpClient() {
    return HttpClients.custom()
        .disableCookieManagement()
        .setDefaultRequestConfig(
            RequestConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(5))
                .setResponseTimeout(Timeout.ofSeconds(5))
                .build())
        .build();
  }

  public MintedToken mintToken(String tenantId, String name) {
    try (HatchetAdminSession s = openSession()) {
      JsonNode body =
          s.postWithAuth(TENANTS_PATH + "/" + tenantId + "/api-tokens", Map.of("name", name));
      String token = body.get("token").asText();
      return new MintedToken(token, tokenIdClaimOf(token));
    }
  }

  private String tokenIdClaimOf(String jwt) {
    String[] parts = jwt.split("\\.");
    if (parts.length != 3) {
      throw new HatchetManagementException(
          "hatchet mint token returned a malformed JWT (expected three dot-separated segments,"
              + " engine behavior drift, IT double-checks)");
    }
    JsonNode claims;
    try {
      claims = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
    } catch (IllegalArgumentException | JacksonException e) {
      throw new HatchetManagementException(
          "hatchet mint token JWT payload is unreadable (base64url JSON expected, engine behavior"
              + " drift, IT double-checks)",
          e);
    }
    JsonNode tokenId = claims.path("token_id");
    if (tokenId.isMissingNode() || tokenId.asText().isBlank()) {
      throw new HatchetManagementException(
          "hatchet mint token JWT is missing the token_id claim (engine behavior drift, IT"
              + " double-checks)");
    }
    return tokenId.asText();
  }

  public List<TokenInfo> listTokens(String tenantId) {
    try (HatchetAdminSession s = openSession()) {
      JsonNode body = s.getWithAuth(TENANTS_PATH + "/" + tenantId + "/api-tokens");
      List<TokenInfo> out = new ArrayList<>();
      for (JsonNode row : body.path("rows")) {
        out.add(new TokenInfo(row.at("/metadata/id").asText(), row.path("name").asText()));
      }
      return out;
    }
  }

  public void revokeToken(String tokenId) {
    try (HatchetAdminSession s = openSession()) {
      s.postWithAuth(API_TOKENS_PATH + "/" + tokenId, Map.of());
    } catch (HatchetManagementException e) {
      if (e.isNotFound()) {
        log.info(
            "[hatchet-admin] revoke token 404 idempotently swallowed (token already gone = target state reached): tokenId={}",
            tokenId);
        return;
      }
      throw e;
    }
    log.info("[hatchet-admin] revoke token ok: tokenId={}", tokenId);
  }

  public void deleteTenant(String tenantId) {
    try (HatchetAdminSession s = openSession()) {
      s.deleteTenant(tenantId);
    } catch (HatchetManagementException e) {
      if (e.isNotFound()) {
        log.info(
            "[hatchet-admin] delete tenant 404 idempotently swallowed (tenant already gone = target state reached): tenantId={}",
            tenantId);
        return;
      }
      throw e;
    }
    log.info("[hatchet-admin] delete tenant ok: tenantId={}", tenantId);
  }

  public HatchetAdminSession openSession() {
    return new HatchetAdminSession(http, baseUrl, login(), this::login);
  }

  @Override
  public void close() throws IOException {
    http.close();
  }

  private String login() {
    Map<String, Object> payload = Map.of("email", adminEmail, "password", adminPassword);
    HttpPost req = new HttpPost(baseUrl + LOGIN_PATH);
    req.setEntity(new StringEntity(writeJson(mapper, payload), ContentType.APPLICATION_JSON));
    String cookie;
    try {
      cookie =
          http.execute(
              req,
              (ClassicHttpResponse resp) -> {
                int status = resp.getCode();
                if (status == 401 || status == 403) {
                  throw new HatchetManagementException(
                      "hatchet management plane login rejected (invalid credentials): status="
                          + status
                          + " path="
                          + LOGIN_PATH,
                      status);
                }
                if (status >= 400) {
                  throw new HatchetManagementException(
                      "hatchet management plane login failed: status="
                          + status
                          + " path="
                          + LOGIN_PATH,
                      status);
                }
                return extractSessionCookie(resp);
              });
    } catch (IOException e) {
      throw new HatchetManagementException(
          "hatchet management plane login IO failed: path=" + LOGIN_PATH, e);
    }
    log.info("[hatchet-admin] login ok: path={} status=200", LOGIN_PATH);
    return cookie;
  }

  private static String extractSessionCookie(ClassicHttpResponse resp) {
    for (Header h : resp.getHeaders("Set-Cookie")) {
      String v = h.getValue();
      if (v != null && v.startsWith(COOKIE_NAME + "=")) {
        String pair = v.split(";", 2)[0];
        return pair.substring(COOKIE_NAME.length() + 1);
      }
    }
    throw new HatchetManagementException(
        "hatchet management plane login response missing Set-Cookie: "
            + COOKIE_NAME
            + " (engine behavior drift, IT double-checks)");
  }

  static boolean isSlugConflict(ClassicHttpResponse resp) {

    try {
      String body = readBody(resp.getEntity());
      return body.contains("already exists");
    } catch (IOException e) {

      log.warn(
          "[hatchet-admin] slug conflict detection failed to read body, treating as generic 400",
          e);
      return false;
    }
  }

  static String writeJson(ObjectMapper mapper, Map<String, Object> payload) {
    return mapper.writeValueAsString(payload);
  }

  static String readBody(HttpEntity entity) throws IOException {
    if (entity == null) {
      return "";
    }

    return new String(EntityUtils.toByteArray(entity), StandardCharsets.UTF_8);
  }
}
