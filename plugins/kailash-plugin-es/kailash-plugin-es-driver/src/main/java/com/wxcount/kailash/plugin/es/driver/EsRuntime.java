/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.es.EsConnection;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.util.Timeout;

@SuppressWarnings("PMD.CouplingBetweenObjects")
final class EsRuntime {

  static final int ES_EXECUTOR_POOL_SIZE = 8;

  static final Consumer<RequestConfig.Builder> REQUEST_TIMEOUT_CONFIG =
      b -> b.setConnectTimeout(Timeout.ofSeconds(5)).setResponseTimeout(Timeout.ofSeconds(10));

  static final Consumer<RequestConfig.Builder> LONG_IO_TIMEOUT_CONFIG =
      b -> b.setConnectTimeout(Timeout.ofSeconds(5)).setResponseTimeout(Timeout.ofSeconds(120));

  private final ConcurrentMap<InstanceHandle, ElasticsearchClient> clientByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<InstanceHandle, ElasticsearchClient> longIoClientByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, ElasticsearchClient> clientFactory;

  private final Function<InstanceHandle, ElasticsearchClient> longIoClientFactory;

  private final Function<InstanceHandle, ExecutorService> executorFactory;

  EsRuntime() {
    this(
        EsRuntime::adminClient,
        handle -> adminClient(handle, LONG_IO_TIMEOUT_CONFIG),
        EsRuntime::sharedEsExecutor);
  }

  EsRuntime(
      Function<InstanceHandle, ElasticsearchClient> clientFactory,
      Function<InstanceHandle, ExecutorService> executorFactory) {
    this(clientFactory, clientFactory, executorFactory);
  }

  EsRuntime(
      Function<InstanceHandle, ElasticsearchClient> clientFactory,
      Function<InstanceHandle, ElasticsearchClient> longIoClientFactory,
      Function<InstanceHandle, ExecutorService> executorFactory) {
    this.clientFactory = clientFactory;
    this.longIoClientFactory = longIoClientFactory;
    this.executorFactory = executorFactory;
  }

  ElasticsearchClient clientFor(InstanceHandle instance) {
    return clientByInstance.computeIfAbsent(instance, k -> clientFactory.apply(instance));
  }

  ElasticsearchClient longIoClientFor(InstanceHandle instance) {
    return longIoClientByInstance.computeIfAbsent(
        instance, k -> longIoClientFactory.apply(instance));
  }

  static final long AWAIT_LIGHT_SECONDS = 60;

  static final long AWAIT_LONG_IO_SECONDS = 300;

  <T> T submitFor(
      InstanceHandle instance,
      com.wxcount.common.error.ErrorCode errorCode,
      long awaitSeconds,
      Callable<T> task) {
    Future<T> future = executorFor(instance).submit(task);
    try {
      return future.get(awaitSeconds, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      throw new InternalErrorException(
          errorCode, "ES operation timed out after " + awaitSeconds + "s", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InternalErrorException(errorCode, e);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() != null ? e.getCause() : e;
      if (cause instanceof InternalErrorException iee) {
        throw iee;
      }
      if (cause instanceof BadRequestException bre) {
        throw bre;
      }
      throw new InternalErrorException(errorCode, cause);
    }
  }

  static ElasticsearchClient slotClientFor(SeedRequest req) {
    return slotClientFor(req, REQUEST_TIMEOUT_CONFIG);
  }

  static ElasticsearchClient slotClientFor(SeedRequest req, Consumer<RequestConfig.Builder> tier) {
    Rest5Client rest5Client =
        Rest5Client.builder(URI.create(slotBaseUrl(req)))
            .setDefaultHeaders(new Header[] {basicAuthHeader(req.slotCredentials())})
            .setRequestConfigCallback(tier)
            .build();
    return new ElasticsearchClient(new Rest5ClientTransport(rest5Client, new JacksonJsonpMapper()));
  }

  static String slotBaseUrl(SeedRequest req) {
    EsConnection connection = (EsConnection) req.connection();
    return connection.scheme()
        + "://"
        + ConnectionUrls.hostPort(connection.host(), connection.port());
  }

  static EsConnection connectionOf(InstanceHandle instance) {
    URI uri;
    try {
      uri = new URI(instance.endpoint());
    } catch (URISyntaxException e) {
      throw badEndpoint(instance.endpoint(), e.getMessage());
    }
    String scheme = uri.getScheme();
    if (!"http".equals(scheme) && !"https".equals(scheme)) {
      throw badEndpoint(instance.endpoint(), "scheme must be http or https");
    }
    if (uri.getHost() == null || uri.getHost().isEmpty()) {
      throw badEndpoint(instance.endpoint(), "missing host");
    }
    if (uri.getPort() < 0) {
      throw badEndpoint(
          instance.endpoint(), "missing port (registered form is http://<host>:<port>)");
    }
    return new EsConnection(scheme, uri.getHost(), uri.getPort());
  }

  private static BadRequestException badEndpoint(String endpoint, String detail) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "invalid elasticsearch instance endpoint: " + detail + ": " + endpoint);
  }

  static String performRawRequestWithBody(ShellRequest req, String method, String path)
      throws java.io.IOException {
    URI endpointUri = URI.create(req.instance().endpoint());
    java.net.URL url = endpointUri.resolve(path).toURL();
    java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
    try {
      conn.setRequestMethod(method);
      conn.setRequestProperty("Content-Type", "application/json");
      Header basicAuth = basicAuthHeader(req.instance().adminCredentials());
      conn.setRequestProperty(basicAuth.getName(), basicAuth.getValue());
      conn.setConnectTimeout(10_000);
      conn.setReadTimeout(30_000);
      if (conn.getResponseCode() >= 300) {
        return null;
      }
      try (java.io.InputStream is = conn.getInputStream();
          java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream()) {
        is.transferTo(buf);
        return buf.toString(StandardCharsets.UTF_8);
      }
    } finally {
      conn.disconnect();
    }
  }

  ExecutorService executorFor(InstanceHandle instance) {
    return executorFactory.apply(instance);
  }

  static void requireParseableEndpoint(InstanceHandle instance) {
    try {
      URI.create(instance.endpoint());
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "invalid elasticsearch endpoint: "
              + instance.endpoint()
              + " (instance="
              + instance.name()
              + ")",
          e);
    }
  }

  static ElasticsearchClient adminClient(InstanceHandle instance) {
    return adminClient(instance, REQUEST_TIMEOUT_CONFIG);
  }

  static ElasticsearchClient adminClient(
      InstanceHandle instance, Consumer<RequestConfig.Builder> tier) {
    Rest5Client rest5Client =
        Rest5Client.builder(URI.create(instance.endpoint()))
            .setDefaultHeaders(new Header[] {basicAuthHeader(instance)})
            .setRequestConfigCallback(tier)
            .build();
    return new ElasticsearchClient(new Rest5ClientTransport(rest5Client, new JacksonJsonpMapper()));
  }

  @SuppressWarnings({"PMD.DoNotUseThreads", "PMD.UnusedFormalParameter"})
  static ExecutorService sharedEsExecutor(InstanceHandle instance) {
    return SharedEsExecutorHolder.INSTANCE;
  }

  static final class SharedEsExecutorHolder {

    @SuppressWarnings("PMD.DoNotUseThreads")
    static final ExecutorService INSTANCE =
        Executors.newFixedThreadPool(
            ES_EXECUTOR_POOL_SIZE, Thread.ofPlatform().name("kailash-es-", 0).factory());
  }

  static Header basicAuthHeader(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();
    String basic =
        Base64.getEncoder()
            .encodeToString(
                (admin.username() + ":" + admin.password()).getBytes(StandardCharsets.UTF_8));
    return new BasicHeader("Authorization", "Basic " + basic);
  }

  static Header basicAuthHeader(SlotCredentials credentials) {
    String basicAuthPayload = credentials.username() + ":" + credentials.password();
    return new BasicHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString(basicAuthPayload.getBytes(StandardCharsets.UTF_8)));
  }

  static int performRawRequest(InstanceHandle instance, String method, String path, String body) {
    return performRawRequest(instance.endpoint(), instance.adminCredentials(), method, path, body);
  }

  static int performRawRequest(SeedRequest req, String method, String path, String body) {
    return performRawRequest(slotBaseUrl(req), req.slotCredentials(), method, path, body);
  }

  static int performRawRequest(
      String endpoint, SlotCredentials credentials, String method, String path, String body) {
    URI endpointUri = URI.create(endpoint);
    java.net.URL url;
    try {
      url = endpointUri.resolve(path).toURL();
    } catch (java.net.MalformedURLException e) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "invalid ES endpoint or path: endpoint=" + endpoint + ", path=" + path,
          e);
    }
    java.net.HttpURLConnection conn = null;
    try {
      conn = (java.net.HttpURLConnection) url.openConnection();
      conn.setRequestMethod(method);
      conn.setRequestProperty("Content-Type", "application/json");

      Header basicAuth = basicAuthHeader(credentials);
      conn.setRequestProperty(basicAuth.getName(), basicAuth.getValue());
      conn.setConnectTimeout(10_000);
      conn.setReadTimeout(30_000);
      if (body != null) {
        conn.setDoOutput(true);
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(bodyBytes.length);
        try (java.io.OutputStream os = conn.getOutputStream()) {
          os.write(bodyBytes);
        }
      }
      return conn.getResponseCode();
    } catch (java.io.IOException e) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED, "raw request failed: " + method + " " + path, e);
    } finally {
      if (conn != null) {
        conn.disconnect();
      }
    }
  }
}
