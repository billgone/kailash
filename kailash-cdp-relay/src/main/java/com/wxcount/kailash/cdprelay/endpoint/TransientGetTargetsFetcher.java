/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.kailash.cdprelay.core.UpstreamConnection;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

@Slf4j
public final class TransientGetTargetsFetcher implements GetTargetsFetcher {

  private static final String METHOD_GET_TARGETS = "Target.getTargets";

  private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(10);

  private final long maxFrameBytes;

  public TransientGetTargetsFetcher(long maxFrameBytes) {
    this.maxFrameBytes = maxFrameBytes;
  }

  @Override
  public List<JsonNode> fetch(String browserWsUrl) {
    CompletableFuture<List<JsonNode>> result = new CompletableFuture<>();
    FetchListener listener = new FetchListener(result);
    UpstreamConnection.open(URI.create(browserWsUrl), listener, maxFrameBytes)
        .whenComplete(
            (connection, error) -> {
              if (error != null) {
                result.completeExceptionally(
                    new ChromeUpstreamException("browser ws connect failed", browserWsUrl, error));
                return;
              }
              if (!listener.attachIfNotAbandoned(connection)) {

                connection.close(1011, "abandoned after timeout");
                return;
              }
              connection.sendOwn(METHOD_GET_TARGETS, null);
            });
    try {
      List<JsonNode> targets = result.get(RESPONSE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] transient getTargets ok: url={}, count={}", browserWsUrl, targets.size());
      }
      return targets;
    } catch (TimeoutException e) {

      result.completeExceptionally(e);
      throw new ChromeUpstreamException("upstream getTargets timeout", browserWsUrl, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      result.completeExceptionally(e);
      throw new ChromeUpstreamException("interrupted while fetching targets", browserWsUrl, e);
    } catch (ExecutionException e) {
      throw new ChromeUpstreamException("upstream getTargets failed", browserWsUrl, e.getCause());
    } finally {

      listener.closeIfOpen();
    }
  }

  private static final class FetchListener implements UpstreamConnection.Listener {

    private final CompletableFuture<List<JsonNode>> result;

    private UpstreamConnection connection;

    FetchListener(CompletableFuture<List<JsonNode>> result) {
      this.result = result;
    }

    @SuppressWarnings("PMD.AvoidSynchronizedStatement")
    boolean attachIfNotAbandoned(UpstreamConnection connection) {
      synchronized (this) {
        if (result.isDone()) {
          return false;
        }
        this.connection = connection;
        return true;
      }
    }

    @SuppressWarnings("PMD.AvoidSynchronizedStatement")
    void closeIfOpen() {
      UpstreamConnection current;
      synchronized (this) {
        current = connection;
      }
      if (current != null) {
        current.close(1000, "getTargets done");
      }
    }

    @Override
    public void onFrame(JsonNode frame, String methodOfPendingCommand) {

      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] transient browser ws unexpected frame dropped: method={}",
            frame.path("method").asString());
      }
    }

    @Override
    public void onOwnResponse(long ownId, JsonNode response) {
      if (result.isDone()) {
        return;
      }
      if (response.has("error")) {
        result.completeExceptionally(
            new ChromeUpstreamException(
                "Target.getTargets error response", response.path("error").toString(), null));
        return;
      }
      List<JsonNode> targets = new ArrayList<>();
      for (JsonNode targetInfo : response.path("result").path("targetInfos")) {
        targets.add(targetInfo);
      }
      result.complete(targets);
    }

    @Override
    public void onClosed(int code, String reason) {
      result.completeExceptionally(
          new ChromeUpstreamException(
              "browser ws closed before getTargets response",
              "code=" + code + ", " + reason,
              null));
    }
  }
}
