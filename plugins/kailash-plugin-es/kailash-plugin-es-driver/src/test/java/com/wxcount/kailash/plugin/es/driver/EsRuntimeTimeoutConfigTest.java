/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.es.EsConnection;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@org.junit.jupiter.api.Timeout(120)
class EsRuntimeTimeoutConfigTest {

  private static final long HANG_MILLIS = 90_000;

  private static HttpServer hangingServer;

  @BeforeAll
  static void startHangingServer() throws IOException {
    hangingServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

    @SuppressWarnings("PMD.DoNotUseThreads")
    java.util.concurrent.ExecutorService handlerPool =
        java.util.concurrent.Executors.newCachedThreadPool(
            r -> {
              Thread t = new Thread(r, "hanging-es-handler");
              t.setDaemon(true);
              return t;
            });
    hangingServer.setExecutor(handlerPool);
    hangingServer.createContext(
        "/",
        exchange -> {

          exchange.getRequestBody().readAllBytes();
          try {
            Thread.sleep(HANG_MILLIS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    hangingServer.start();
  }

  @AfterAll
  static void stopHangingServer() {
    hangingServer.stop(0);
  }

  @Test
  void requestTimeoutConfig_connect5sResponse10s() {
    RequestConfig.Builder builder = RequestConfig.custom();
    EsRuntime.REQUEST_TIMEOUT_CONFIG.accept(builder);
    RequestConfig built = builder.build();

    assertThat(built.getConnectTimeout()).isEqualTo(Timeout.ofSeconds(5));
    assertThat(built.getResponseTimeout()).isEqualTo(Timeout.ofSeconds(10));
  }

  @Test
  void longIoTimeoutConfig_connect5sResponse120s() {
    RequestConfig.Builder builder = RequestConfig.custom();
    EsRuntime.LONG_IO_TIMEOUT_CONFIG.accept(builder);
    RequestConfig built = builder.build();

    assertThat(built.getConnectTimeout()).isEqualTo(Timeout.ofSeconds(5));
    assertThat(built.getResponseTimeout()).isEqualTo(Timeout.ofSeconds(120));
  }

  @Test
  void slotClientFor_tierParam_takesEffect() {
    Consumer<RequestConfig.Builder> twoSecondTier =
        b -> b.setConnectTimeout(Timeout.ofSeconds(5)).setResponseTimeout(Timeout.ofSeconds(2));

    long start = System.nanoTime();
    assertThatThrownBy(
            () -> EsRuntime.slotClientFor(seedRequest(), twoSecondTier).cluster().health())
        .isInstanceOf(Exception.class);
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(elapsedMs).isBetween(2_000L, 8_000L);
  }

  @Test
  void slotClientFor_defaultTier_killsHangingRequest() {
    long start = System.nanoTime();
    assertThatThrownBy(() -> EsRuntime.slotClientFor(seedRequest()).cluster().health())
        .isInstanceOf(Exception.class);
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(elapsedMs).isBetween(10_000L, 30_000L);
  }

  private static SeedRequest seedRequest() {
    InetSocketAddress addr = hangingServer.getAddress();
    return new SeedRequest(
        "slot-ut",
        "kg-00000000-idx",
        new SlotCredentials("es-ut", "pw", null),
        new EsConnection("http", addr.getHostString(), addr.getPort()),
        null);
  }

  @Test
  void awaitTiers_light60sLongIo300s() {
    assertThat(EsRuntime.AWAIT_LIGHT_SECONDS).isEqualTo(60);
    assertThat(EsRuntime.AWAIT_LONG_IO_SECONDS).isEqualTo(300);
  }

  @Test
  void submitFor_timeoutThrowsAndCancelsTask() throws Exception {
    ExecutorService singleThread = Executors.newSingleThreadExecutor();
    try {
      EsRuntime runtime = new EsRuntime(h -> null, h -> singleThread);
      CountDownLatch taskStarted = new CountDownLatch(1);
      CountDownLatch taskInterrupted = new CountDownLatch(1);
      AtomicBoolean interruptedFlag = new AtomicBoolean(false);

      long start = System.nanoTime();
      assertThatThrownBy(
              () ->
                  runtime.submitFor(
                      instanceHandle(),
                      SlotErrorCode.PROVISION_FAILED,
                      2,
                      () -> {
                        taskStarted.countDown();
                        try {
                          Thread.sleep(30_000);
                        } catch (InterruptedException e) {
                          interruptedFlag.set(true);
                          taskInterrupted.countDown();
                        }
                        return null;
                      }))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("timed out after 2s");
      long elapsedMs = (System.nanoTime() - start) / 1_000_000;

      assertThat(elapsedMs).isBetween(2_000L, 8_000L);

      assertThat(taskStarted.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      assertThat(taskInterrupted.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      assertThat(interruptedFlag).isTrue();
    } finally {
      singleThread.shutdownNow();
    }
  }

  @Test
  void submitFor_typedInternalError_passesThroughUnwrapped() {
    ExecutorService direct = Executors.newSingleThreadExecutor();
    try {
      EsRuntime runtime = new EsRuntime(h -> null, h -> direct);
      InternalErrorException typed =
          new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, "typed boom");

      assertThatThrownBy(
              () ->
                  runtime.submitFor(
                      instanceHandle(),
                      SlotErrorCode.SNAPSHOT_FAILED,
                      5,
                      () -> {
                        throw typed;
                      }))
          .isSameAs(typed);
    } finally {
      direct.shutdownNow();
    }
  }

  @Test
  void submitFor_badRequestPassesThroughUnwrapped() {
    ExecutorService direct = Executors.newSingleThreadExecutor();
    try {
      EsRuntime runtime = new EsRuntime(h -> null, h -> direct);
      com.wxcount.common.exception.BadRequestException typed =
          new com.wxcount.common.exception.BadRequestException(
              com.wxcount.common.error.SystemErrorCode.INVALID_ARGUMENT, "ut bad request");

      assertThatThrownBy(
              () ->
                  runtime.submitFor(
                      instanceHandle(),
                      SlotErrorCode.PROVISION_FAILED,
                      5,
                      () -> {
                        throw typed;
                      }))
          .isSameAs(typed);
    } finally {
      direct.shutdownNow();
    }
  }

  @Test
  void productionConstructor_lightAndWideTierFactoriesBuild() {
    EsRuntime runtime = new EsRuntime();

    assertThat(EsRuntime.adminClient(instanceHandle())).isNotNull();
    assertThat(runtime.clientFor(instanceHandle())).isNotNull();
    assertThat(runtime.longIoClientFor(instanceHandle())).isNotNull();
    assertThat(EsRuntime.sharedEsExecutor(null)).isNotNull();
  }

  private static com.wxcount.kailash.sdk.dto.InstanceHandle instanceHandle() {
    InetSocketAddress addr = hangingServer.getAddress();
    return new com.wxcount.kailash.sdk.dto.InstanceHandle(
        "it-timeout-ut",
        "elasticsearch",
        "9.4.2",
        "http://" + addr.getHostString() + ":" + addr.getPort(),
        null,
        new SlotCredentials("es-ut", "pw", null),
        null);
  }
}
