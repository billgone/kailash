/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.kailash.cdprelay.core.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

public final class UpstreamJsonClient {

  private final HttpClient httpClient = HttpClient.newHttpClient();
  private final Duration timeout;

  public UpstreamJsonClient(Duration timeout) {
    this.timeout = timeout;
  }

  public JsonNode get(String url) {
    HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build();
    HttpResponse<String> response;
    try {
      response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new ChromeUpstreamException("upstream chrome unreachable", url, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ChromeUpstreamException("interrupted while fetching upstream chrome", url, e);
    }
    if (response.statusCode() / 100 != 2) {
      throw new ChromeUpstreamException(
          "upstream chrome returned " + response.statusCode(), url, null);
    }
    try {
      return Json.MAPPER.readTree(response.body());
    } catch (JacksonException e) {
      throw new ChromeUpstreamException("upstream chrome returned invalid JSON", url, e);
    }
  }

  public String browserWsUrl(String chromeHttpBase) {
    JsonNode version = get(chromeHttpBase + "/json/version");
    String wsUrl = version.path("webSocketDebuggerUrl").asString(null);
    if (wsUrl == null || wsUrl.isBlank()) {
      throw new ChromeUpstreamException(
          "upstream /json/version missing webSocketDebuggerUrl", chromeHttpBase, null);
    }
    return wsUrl;
  }
}
