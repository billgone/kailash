/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.core.Json;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CdpDiscoveryControllerTest {

  private static final String SLOT_ID = "slot-1";
  private static final String CONTEXT_ID = "ctx-1";
  private static final String HOST = "kailash.example:18080";

  private volatile String versionBody =
      "{\"Browser\":\"Chrome/149.0.7399.0\",\"Protocol-Version\":\"1.3\","
          + "\"User-Agent\":\"headless\","
          + "\"webSocketDebuggerUrl\":\"ws://10.1.2.3:9222/devtools/browser/AAA\"}";

  private volatile int versionStatus = 200;

  private HttpServer upstream;
  private String chromeHttpBase;
  private MockMvc mvc;
  private RelayAuthorizer authorizer;

  @BeforeEach
  void setUp() throws IOException {
    AuthContext.set("7", "tester", UserRole.USER);
    upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    upstream.createContext(
        "/json/version",
        exchange -> {
          byte[] body = versionBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
          exchange.sendResponseHeaders(versionStatus, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    upstream.start();
    chromeHttpBase = "http://127.0.0.1:" + upstream.getAddress().getPort();
    authorizer = Mockito.mock(RelayAuthorizer.class);
    Mockito.when(authorizer.authorize(Mockito.anyString()))
        .thenAnswer(
            invocation ->
                new RelayAuthorizer.SlotView(
                    invocation.getArgument(0, String.class),
                    "chrome",
                    CONTEXT_ID,
                    "chrome-1",
                    chromeHttpBase,
                    Instant.now().plusSeconds(600)));
    UpstreamJsonClient upstreamJson = new UpstreamJsonClient(Duration.ofSeconds(5));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new CdpDiscoveryController(
                    new RelaySeams(
                        TestObjectProviders.fixed(authorizer),
                        TestObjectProviders.fixed(category -> null)),
                    upstreamJson,
                    new CdpTargetCatalog(upstreamJson, url -> List.of())))
            .setControllerAdvice(new BaseExceptionStatusAdvice())
            .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
            .build();
  }

  @AfterEach
  void tearDown() {
    upstream.stop(0);
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "① version: webSocketDebuggerUrl rewritten to the relay browser-level bridge address"
          + " per request Host header, other fields passed through")
  void version_rewritesWsUrlByHostHeader() throws Exception {
    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.webSocketDebuggerUrl")
                .value("ws://" + HOST + "/api/slots/" + SLOT_ID + "/cdp"))
        .andExpect(jsonPath("$.Browser").value("Chrome/149.0.7399.0"))
        .andExpect(jsonPath("$['Protocol-Version']").value("1.3"))
        .andExpect(

            content().string(not(containsString("10.1.2.3"))));
  }

  @Test
  @DisplayName(
      "② version: upstream missing webSocketDebuggerUrl → 502, error body without the"
          + " upstream address (fail-fast, no pass-through of responses lacking an address)")
  void version_missingWsDebuggerUrl_badGateway() throws Exception {
    versionBody = "{\"Browser\":\"Chrome/149.0.7399.0\"}";

    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.error").exists())
        .andExpect(content().string(not(containsString(chromeHttpBase))));
  }

  @Test
  @DisplayName(
      "③ version: upstream 5xx → 502, error body without the upstream address (real"
          + " UpstreamJsonClient path)")
  void version_upstreamError_badGateway() throws Exception {
    versionStatus = 500;

    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.error").exists())
        .andExpect(content().string(not(containsString(chromeHttpBase))));
  }

  @Test
  @DisplayName(
      "④ list: filtered by contextId keeping only this slot's targets, url/"
          + "webSocketDebuggerUrl rewritten to proxy page-level addresses, foreign slot"
          + " targets absent")
  void list_filtersByContextIdAndRewritesUrls() throws Exception {
    AtomicReference<String> fetchedBrowserWsUrl = new AtomicReference<>();
    UpstreamJsonClient upstreamJson = new UpstreamJsonClient(Duration.ofSeconds(5));
    GetTargetsFetcher fetcher =
        browserWsUrl -> {
          fetchedBrowserWsUrl.set(browserWsUrl);
          return List.of(
              targetInfo("T1", CONTEXT_ID, "page-one"),
              targetInfo("T2", "ctx-foreign", "foreign-page"),
              noContextTarget("T3"));
        };
    mvc =
        MockMvcBuilders.standaloneSetup(
                new CdpDiscoveryController(
                    new RelaySeams(
                        TestObjectProviders.fixed(authorizer),
                        TestObjectProviders.fixed(category -> null)),
                    upstreamJson,
                    new CdpTargetCatalog(upstreamJson, fetcher)))
            .setControllerAdvice(new BaseExceptionStatusAdvice())
            .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
            .build();

    mvc.perform(get("/api/slots/slot-1/cdp/json/list").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].id").value("T1"))
        .andExpect(jsonPath("$[0].title").value("page-one"))
        .andExpect(jsonPath("$[0].type").value("page"))
        .andExpect(
            jsonPath("$[0].url")
                .value("ws://" + HOST + "/api/slots/" + SLOT_ID + "/cdp?targetId=T1"))
        .andExpect(
            jsonPath("$[0].webSocketDebuggerUrl")
                .value("ws://" + HOST + "/api/slots/" + SLOT_ID + "/cdp?targetId=T1"))
        .andExpect(content().string(not(containsString("T2"))))
        .andExpect(content().string(not(containsString("T3"))));

    assertThat(fetchedBrowserWsUrl.get()).isEqualTo("ws://10.1.2.3:9222/devtools/browser/AAA");
  }

  @Test
  @DisplayName(
      "④b list: item without targetId is skipped (fail-closed), valid targets still rendered")
  void list_itemWithoutTargetIdIsSkipped() throws Exception {
    UpstreamJsonClient upstreamJson = new UpstreamJsonClient(Duration.ofSeconds(5));
    tools.jackson.databind.JsonNode noTargetId = Json.MAPPER.createObjectNode().put("type", "page");
    GetTargetsFetcher fetcher =
        browserWsUrl -> List.of(noTargetId, targetInfo("T9", CONTEXT_ID, "kept"));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new CdpDiscoveryController(
                    new RelaySeams(
                        TestObjectProviders.fixed(authorizer),
                        TestObjectProviders.fixed(category -> null)),
                    upstreamJson,
                    new CdpTargetCatalog(upstreamJson, fetcher)))
            .setControllerAdvice(new BaseExceptionStatusAdvice())
            .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
            .build();

    mvc.perform(get("/api/slots/slot-1/cdp/json/list").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].id").value("T9"));
  }

  @Test
  @DisplayName(
      "②b version: upstream /json/version is not a JSON object (array) → 502, error body"
          + " without the upstream address")
  void version_upstreamNotAnObject_badGateway() throws Exception {
    versionBody = "[{\"Browser\":\"Chrome/149.0.7399.0\"}]";

    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.error").exists())
        .andExpect(content().string(not(containsString(chromeHttpBase))));
  }

  @Test
  @DisplayName(
      "⑤ seam denial: 403 (Forbidden) / 404 (NotFound) passed through per host advice contract")
  void seamDenial_mapsSeemlessHttpStatus() throws Exception {
    Mockito.doThrow(new ForbiddenException(AuthErrorCode.FORBIDDEN))
        .when(authorizer)
        .authorize(SLOT_ID);
    mvc.perform(get("/api/slots/slot-1/cdp/json/list").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isForbidden());

    Mockito.doThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND))
        .when(authorizer)
        .authorize(SLOT_ID);
    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("⑥ missing seam (host has no seam bean) → 503")
  void seamAbsent_serviceUnavailable() throws Exception {
    UpstreamJsonClient upstreamJson = new UpstreamJsonClient(Duration.ofSeconds(5));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new CdpDiscoveryController(
                    new RelaySeams(TestObjectProviders.absent(), TestObjectProviders.absent()),
                    upstreamJson,
                    new CdpTargetCatalog(upstreamJson, url -> List.of())))
            .setControllerAdvice(new BaseExceptionStatusAdvice())
            .build();

    mvc.perform(get("/api/slots/slot-1/cdp/json/version").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isServiceUnavailable());
  }

  @Test
  @DisplayName(
      "⑦ list: upstream target fetch failure (ChromeUpstreamException) → 502, detail-level"
          + " address stays out of the error body")
  void list_upstreamFetchFailure_badGateway() throws Exception {
    UpstreamJsonClient upstreamJson = new UpstreamJsonClient(Duration.ofSeconds(5));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new CdpDiscoveryController(
                    new RelaySeams(
                        TestObjectProviders.fixed(authorizer),
                        TestObjectProviders.fixed(category -> null)),
                    upstreamJson,
                    new CdpTargetCatalog(
                        upstreamJson,
                        url -> {
                          throw new ChromeUpstreamException(
                              "upstream chrome unreachable", "http://10.1.2.3:9222", null);
                        })))
            .setControllerAdvice(new BaseExceptionStatusAdvice())
            .build();

    mvc.perform(get("/api/slots/slot-1/cdp/json/list").header(HttpHeaders.HOST, HOST))
        .andExpect(status().isBadGateway())
        .andExpect(content().string(not(containsString("10.1.2.3"))));
  }

  private static JsonNode targetInfo(String targetId, String contextId, String title) {
    return Json.MAPPER.readTree(
        "{\"targetId\":\""
            + targetId
            + "\",\"type\":\"page\",\"title\":\""
            + title
            + "\",\"url\":\"http://page/\","
            + "\"browserContextId\":\""
            + contextId
            + "\"}");
  }

  private static JsonNode noContextTarget(String targetId) {
    return Json.MAPPER.readTree(
        "{\"targetId\":\"" + targetId + "\",\"type\":\"browser\",\"title\":\"Browser\"}");
  }

  @RestControllerAdvice
  static class BaseExceptionStatusAdvice {

    @ExceptionHandler(BaseException.class)
    ResponseEntity<Void> map(BaseException e) {
      return ResponseEntity.status(e.getHttpStatus()).build();
    }
  }
}
