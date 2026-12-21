/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.DefaultRemoteErrorMapper;
import com.wxcount.common.rest.HeaderProvider;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.common.rest.HttpMessageSerializer;
import com.wxcount.common.rest.RemoteErrorMapper;
import com.wxcount.kailash.client.api.AuthControllerApi;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.util.Timeout;

public final class KailashClient implements AutoCloseable {

  private static final String AUTHORIZATION = "authorization";

  private final ApiClient apiClient;
  private final HttpExchange loginExchange;
  private final ConcurrentHeaderProvider headerProvider;
  private final ReentrantLock authLock = new ReentrantLock();

  private KailashClient(
      ApiClient apiClient, HttpExchange loginExchange, ConcurrentHeaderProvider headerProvider) {
    this.apiClient = apiClient;
    this.loginExchange = loginExchange;
    this.headerProvider = headerProvider;
  }

  public static Builder builder(String baseUrl, Credentials credentials) {
    return new Builder(baseUrl, Objects.requireNonNull(credentials, "credentials is required"));
  }

  public ApiClient apiClient() {
    return apiClient;
  }

  public HttpExchange exchange() {
    return apiClient.exchange();
  }

  @Override
  public void close() throws IOException {
    apiClient.close();
  }

  public void login(String username, String password) {
    authLock.lock();
    try {
      String token = ClientFactory.login(loginExchange, username, password);
      headerProvider.withBearerToken(token);
    } finally {
      authLock.unlock();
    }
  }

  public void logout() {
    authLock.lock();
    try {
      try {
        new AuthControllerApi(apiClient).logout();
      } finally {
        headerProvider.clearAuthorization();
      }
    } finally {
      authLock.unlock();
    }
  }

  public static final class Builder {

    private final String baseUrl;
    private final Credentials credentials;
    private Timeout timeout = ApiClient.DEFAULT_TIMEOUT;
    private final Map<String, String> defaultHeaders = new ConcurrentHashMap<>();
    private RemoteErrorMapper errorMapper;

    private Builder(String baseUrl, Credentials credentials) {
      this.baseUrl = baseUrl;
      this.credentials = credentials;
    }

    public Builder timeout(Timeout timeout) {
      this.timeout = timeout;
      return this;
    }

    public Builder defaultHeader(String name, String value) {
      Objects.requireNonNull(name, "name is required");
      Objects.requireNonNull(value, "value is required");
      defaultHeaders.put(name, value);
      return this;
    }

    public Builder errorMapper(RemoteErrorMapper errorMapper) {
      this.errorMapper = errorMapper;
      return this;
    }

    public KailashClient build() {
      ClientFactory factory =
          new ClientFactory(baseUrl, timeout, Map.copyOf(defaultHeaders), errorMapper);
      return factory.create(credentials);
    }
  }

  private static final class ClientFactory {

    private final String baseUrl;
    private final Timeout timeout;
    private final Map<String, String> defaultHeaders;
    private final RemoteErrorMapper errorMapper;

    private ClientFactory(
        String baseUrl,
        Timeout timeout,
        Map<String, String> defaultHeaders,
        RemoteErrorMapper errorMapper) {
      this.baseUrl = baseUrl;
      this.timeout = timeout;
      this.defaultHeaders = defaultHeaders;
      this.errorMapper = errorMapper;
    }

    @SuppressWarnings("PMD.CloseResource")
    private KailashClient create(Credentials credentials) {
      HttpMessageSerializer serializer = KailashClientJacksonSerializer.INSTANCE;
      RemoteErrorMapper mapper =
          errorMapper != null ? errorMapper : new DefaultRemoteErrorMapper(serializer);
      RequestConfig requestConfig =
          RequestConfig.custom()
              .setConnectionRequestTimeout(timeout)
              .setResponseTimeout(timeout)
              .build();
      CloseableHttpClient httpClient =
          HttpClients.custom().setDefaultRequestConfig(requestConfig).build();
      try {
        ConcurrentHeaderProvider headers = new ConcurrentHeaderProvider(defaultHeaders);
        ConcurrentHeaderProvider loginHeaders = new ConcurrentHeaderProvider(defaultHeaders);
        HttpExchange loginExchange =
            new HttpExchange(httpClient, serializer, loginHeaders, mapper, baseUrl);
        HttpExchange httpExchange =
            new HttpExchange(httpClient, serializer, headers, mapper, baseUrl);

        String token = null;
        if ("password".equals(credentials.kind())) {
          token = login(loginExchange, credentials.username(), credentials.password());
        } else if ("token".equals(credentials.kind())) {
          token = credentials.token();
        }
        headers.withBearerToken(token);

        ApiClient shell =
            ApiClient.builder().baseUrl(baseUrl).timeout(timeout).serializer(serializer).build();
        ApiClient transport = new StableApiClient(shell, httpClient, httpExchange);
        return new KailashClient(transport, loginExchange, headers);
      } catch (RuntimeException | Error e) {
        try {
          httpClient.close();
        } catch (IOException closeException) {
          e.addSuppressed(closeException);
        }
        throw e;
      }
    }

    private static String login(HttpExchange loginExchange, String username, String password) {
      LoginResult result =
          loginExchange.post(
              "/api/auth/login", new LoginRequest(username, password), LoginResult.class);
      if (result == null || result.token() == null || result.token().isBlank()) {
        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE, "kailash login response missing token");
      }
      return result.token();
    }
  }

  private static final class StableApiClient extends ApiClient {

    private final CloseableHttpClient httpClient;
    private final HttpExchange httpExchange;
    private final AtomicBoolean closed = new AtomicBoolean();

    private StableApiClient(
        ApiClient shell, CloseableHttpClient httpClient, HttpExchange httpExchange) {
      super(shell);
      this.httpClient = httpClient;
      this.httpExchange = httpExchange;
      try {
        shell.close();
      } catch (IOException e) {
        throw new InternalErrorException(SystemErrorCode.CLIENT_IO_ERROR, e);
      }
    }

    @Override
    public HttpExchange exchange() {
      return httpExchange;
    }

    @Override
    public void close() throws IOException {
      if (closed.compareAndSet(false, true)) {
        httpClient.close();
      }
    }
  }

  private static final class ConcurrentHeaderProvider implements HeaderProvider {

    private final Map<String, String> headers = new ConcurrentHashMap<>();

    private ConcurrentHeaderProvider(Map<String, String> initialHeaders) {
      initialHeaders.forEach(
          (name, value) -> {
            if (!AUTHORIZATION.equalsIgnoreCase(name)) {
              headers.put(name.toLowerCase(Locale.ROOT), value);
            }
          });
    }

    @Override
    public Map<String, String> headers() {
      return Map.copyOf(headers);
    }

    @Override
    public ConcurrentHeaderProvider withBearerToken(String token) {
      if (token != null && !token.isBlank()) {
        headers.put(AUTHORIZATION, "Bearer " + token);
      }
      return this;
    }

    private void clearAuthorization() {
      headers.remove(AUTHORIZATION);
    }

    @Override
    public ConcurrentHeaderProvider withHeader(String name, String value) {
      if (value != null) {
        if (AUTHORIZATION.equalsIgnoreCase(name)) {
          headers.remove(AUTHORIZATION);
        } else {
          headers.put(name.toLowerCase(Locale.ROOT), value);
        }
      }
      return this;
    }
  }
}
