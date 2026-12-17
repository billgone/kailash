/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.chrome.driver.TransientCdpClient.CdpCommandException;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

public class ChromeCdpAdmin {

  private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(2);

  private static final HttpClient PROBE_HTTP_CLIENT =
      HttpClient.newBuilder().connectTimeout(PROBE_TIMEOUT).build();

  private final ChromePluginProperties properties;
  private final Function<String, TransientCdpClient> clientFactory;
  private final Function<String, TransientCdpClient> probeClientFactory;

  public ChromeCdpAdmin(ChromePluginProperties properties) {
    this(
        properties,
        TransientCdpClient::open,
        endpoint -> TransientCdpClient.open(endpoint, PROBE_TIMEOUT, PROBE_TIMEOUT));
  }

  ChromeCdpAdmin(
      ChromePluginProperties properties,
      Function<String, TransientCdpClient> clientFactory,
      Function<String, TransientCdpClient> probeClientFactory) {
    this.properties = properties;
    this.clientFactory = clientFactory;
    this.probeClientFactory = probeClientFactory;
  }

  public String createShell(String endpoint, Integer proxyPort) {
    Map<String, Object> contextParams =
        proxyPort == null
            ? Map.of()
            : Map.of(
                "proxyServer",
                "socks5://" + properties.getTunnelHost() + ":" + proxyPort,
                "proxyBypassList",
                "<-loopback>");
    String contextId = null;
    try (TransientCdpClient client = clientFactory.apply(endpoint)) {
      contextId =
          client
              .send("Target.createBrowserContext", contextParams, CreateBrowserContextResult.class)
              .browserContextId();
      client.send(
          "Target.createTarget",
          Map.of("url", "about:blank", "browserContextId", contextId),
          CreateTargetResult.class);
      return contextId;
    } catch (RuntimeException e) {

      if (contextId == null) {
        throw e;
      }
      throw new ShellBuildException(contextId, e);
    }
  }

  public DisposeOutcome disposeBrowserContext(String endpoint, String contextId) {
    try (TransientCdpClient client = clientFactory.apply(endpoint)) {
      client.send(
          "Target.disposeBrowserContext", Map.of("browserContextId", contextId), JsonNode.class);
      return new DisposeOutcome(DisposeOutcome.Status.DISPOSED, null);
    } catch (CdpCommandException e) {
      if (isMissingContextError(e)) {
        return new DisposeOutcome(DisposeOutcome.Status.ALREADY_GONE, e.getMessage());
      }
      throw e;
    }
  }

  public List<String> listBrowserContextIds(String endpoint) {
    try (TransientCdpClient client = probeClientFactory.apply(endpoint)) {
      List<String> ids =
          client
              .send("Target.getBrowserContexts", Map.of(), GetBrowserContextsResult.class)
              .browserContextIds();
      return ids == null ? List.of() : ids;
    }
  }

  public long countTargetsInContext(String endpoint, String contextId) {
    try (TransientCdpClient client = clientFactory.apply(endpoint)) {
      return countTargetsInContext(client, contextId);
    }
  }

  public int fetchVersionStatusCode(String endpoint) throws InterruptedException {
    HttpResponse<String> response;
    try {
      response =
          WsTransientCdpClient.fetchVersionResponse(PROBE_HTTP_CLIENT, endpoint, PROBE_TIMEOUT);
    } catch (IOException | RuntimeException e) {
      throw new ChromeCdpAdminException("/json/version probe failed: " + e);
    }
    int statusCode = response.statusCode();
    if (statusCode < 200 || statusCode >= 300) {
      throw new ChromeCdpAdminException("/json/version HTTP " + statusCode);
    }
    return statusCode;
  }

  private static boolean isMissingContextError(CdpCommandException error) {
    String message = error.getMessage();
    return message.contains("No target")
        || message.contains("Failed to find browser context")
        || message.contains("Failed to find context with id");
  }

  private static long countTargetsInContext(TransientCdpClient client, String contextId) {
    GetTargetsResult targets = client.send("Target.getTargets", Map.of(), GetTargetsResult.class);
    List<TargetInfo> targetInfos = targets.targetInfos();
    if (targetInfos == null) {
      return 0L;
    }
    return targetInfos.stream().filter(info -> contextId.equals(info.browserContextId())).count();
  }

  record DisposeOutcome(Status status, String goneReason) {

    enum Status {
      DISPOSED,
      ALREADY_GONE
    }

    boolean alreadyGone() {
      return status == Status.ALREADY_GONE;
    }
  }

  static final class ChromeCdpAdminException extends BaseException {

    ChromeCdpAdminException(String message) {
      super(SystemErrorCode.IO_ERROR, message);
    }

    @Override
    protected void validateHttpStatus(com.wxcount.common.error.ErrorCode errorCode) {

    }
  }

  static final class ShellBuildException extends BaseException {

    private final String contextId;

    private final RuntimeException cause;

    ShellBuildException(String contextId, RuntimeException cause) {
      super(SystemErrorCode.IO_ERROR, cause);
      this.contextId = contextId;
      this.cause = cause;
    }

    @Override
    protected void validateHttpStatus(com.wxcount.common.error.ErrorCode errorCode) {

    }

    String contextId() {
      return contextId;
    }

    RuntimeException cause() {
      return cause;
    }
  }

  record CreateBrowserContextResult(String browserContextId) {}

  record CreateTargetResult(String targetId) {}

  record GetBrowserContextsResult(List<String> browserContextIds) {}

  record GetTargetsResult(List<TargetInfo> targetInfos) {}

  record TargetInfo(String browserContextId) {}
}
