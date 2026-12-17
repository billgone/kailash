/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.kailash.plugin.chrome.driver.TransientCdpClient.CdpCommandException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChromeCdpAdminTest {

  private static final String ENDPOINT = "http://chrome-test:9222";

  private static final class FakeCdpClient implements TransientCdpClient {
    private final Map<String, Object> script;
    private final List<String> sentMethods;
    private final List<Object> sentParams;
    boolean closed;

    FakeCdpClient(Map<String, Object> script, List<String> sentMethods, List<Object> sentParams) {
      this.script = script;
      this.sentMethods = sentMethods;
      this.sentParams = sentParams;
    }

    @Override
    public <T> T send(String method, Object params, Class<T> resultType) {
      sentMethods.add(method);
      sentParams.add(params);
      Object outcome = script.get(method);
      if (outcome instanceof RuntimeException failure) {
        throw failure;
      }
      return resultType.cast(outcome);
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static final class FakeFactory implements Function<String, TransientCdpClient> {
    private final List<Map<String, Object>> scriptsPerOpen;
    final List<String> openedEndpoints = new ArrayList<>();
    final List<FakeCdpClient> clients = new ArrayList<>();
    final List<String> sentMethods = new ArrayList<>();
    final List<Object> sentParams = new ArrayList<>();
    private int openCount;

    FakeFactory(List<Map<String, Object>> scriptsPerOpen) {
      this.scriptsPerOpen = scriptsPerOpen;
    }

    @Override
    public TransientCdpClient apply(String endpoint) {
      openedEndpoints.add(endpoint);
      Map<String, Object> script =
          openCount < scriptsPerOpen.size() ? scriptsPerOpen.get(openCount) : Map.of();
      openCount++;
      FakeCdpClient client = new FakeCdpClient(script, sentMethods, sentParams);
      clients.add(client);
      return client;
    }
  }

  private static ChromePluginProperties propertiesWithTunnelHost(String tunnelHost) {
    ChromePluginProperties properties = new ChromePluginProperties();
    properties.setTunnelHost(tunnelHost);
    return properties;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> paramsAt(FakeFactory cdp, int index) {
    return (Map<String, Object>) cdp.sentParams.get(index);
  }

  @Test
  @DisplayName(
      "createShell: no proxyPort → one connection serially runs createBrowserContext →"
          + " createTarget(about:blank, ctx); returns the contextId and closes the connection")
  void createShell_noProxy_oneConnectionTwoCommands() {
    FakeFactory cdp =
        new FakeFactory(
            List.of(
                Map.of(
                    "Target.createBrowserContext",
                    new ChromeCdpAdmin.CreateBrowserContextResult("CTX1"),
                    "Target.createTarget",
                    new ChromeCdpAdmin.CreateTargetResult("T1"))));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    String contextId = admin.createShell(ENDPOINT, null);

    assertThat(contextId).isEqualTo("CTX1");
    assertThat(cdp.openedEndpoints).containsExactly(ENDPOINT);
    assertThat(cdp.sentMethods)
        .containsExactly("Target.createBrowserContext", "Target.createTarget");
    assertThat(paramsAt(cdp, 0)).isEmpty();
    assertThat(paramsAt(cdp, 1))
        .containsEntry("url", "about:blank")
        .containsEntry("browserContextId", "CTX1");
    assertThat(cdp.clients).hasSize(1);
    assertThat(cdp.clients.get(0).closed).isTrue();
  }

  @Test
  @DisplayName(
      "createShell: proxyPort set → createBrowserContext carries socks5 proxyServer +"
          + " proxyBypassList=<-loopback>")
  void createShell_withProxy_injectsProxyParams() {
    FakeFactory cdp =
        new FakeFactory(
            List.of(
                Map.of(
                    "Target.createBrowserContext",
                    new ChromeCdpAdmin.CreateBrowserContextResult("CTX1"),
                    "Target.createTarget",
                    new ChromeCdpAdmin.CreateTargetResult("T1"))));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("tunnel-x"), cdp, cdp);

    admin.createShell(ENDPOINT, 11081);

    assertThat(paramsAt(cdp, 0))
        .containsExactlyEntriesOf(
            Map.of("proxyServer", "socks5://tunnel-x:11081", "proxyBypassList", "<-loopback>"));
  }

  @Test
  @DisplayName(
      "createShell: createTarget step fails → ShellBuildException carries the half-built"
          + " contextId and the original error (the driver's cleanup input)")
  void createShell_targetStepFailure_carriesHalfBuiltContext() {
    RuntimeException boom = new IllegalStateException("createTarget exploded");
    FakeFactory cdp =
        new FakeFactory(
            List.of(
                Map.of(
                    "Target.createBrowserContext",
                    new ChromeCdpAdmin.CreateBrowserContextResult("CTX1"),
                    "Target.createTarget",
                    boom)));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    assertThatThrownBy(() -> admin.createShell(ENDPOINT, null))
        .isInstanceOf(ChromeCdpAdmin.ShellBuildException.class)
        .satisfies(
            e -> {
              ChromeCdpAdmin.ShellBuildException sbe = (ChromeCdpAdmin.ShellBuildException) e;
              assertThat(sbe.contextId()).isEqualTo("CTX1");
              assertThat(sbe.cause()).isSameAs(boom);
            });
    assertThat(cdp.clients.get(0).closed).isTrue();
  }

  @Test
  @DisplayName("createShell: createBrowserContext step fails → original error rethrown as-is")
  void createShell_contextStepFailure_rethrowsOriginal() {
    RuntimeException boom = new IllegalStateException("createBrowserContext exploded");
    FakeFactory cdp = new FakeFactory(List.of(Map.of("Target.createBrowserContext", boom)));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    assertThatThrownBy(() -> admin.createShell(ENDPOINT, null)).isSameAs(boom);
  }

  @Test
  @DisplayName("disposeBrowserContext: success → DISPOSED (goneReason=null)")
  void disposeBrowserContext_success() {
    FakeFactory cdp = new FakeFactory(List.of(Map.of()));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    ChromeCdpAdmin.DisposeOutcome outcome = admin.disposeBrowserContext(ENDPOINT, "CTX1");

    assertThat(outcome.status()).isEqualTo(ChromeCdpAdmin.DisposeOutcome.Status.DISPOSED);
    assertThat(outcome.goneReason()).isNull();
    assertThat(outcome.alreadyGone()).isFalse();
    assertThat(cdp.sentMethods).containsExactly("Target.disposeBrowserContext");
    assertThat(paramsAt(cdp, 0)).containsEntry("browserContextId", "CTX1");
  }

  @Test
  @DisplayName(
      "disposeBrowserContext: the three \"context not found\" message variants → ALREADY_GONE,"
          + " goneReason carries the original exception message")
  void disposeBrowserContext_goneFamily_alreadyGone() {

    List<String> goneMessages =
        List.of(
            "Failed to find context with id ABCD",
            "No target with given id found",
            "Failed to find browser context with given id");
    for (String goneMessage : goneMessages) {
      CdpCommandException gone =
          new CdpCommandException("Target.disposeBrowserContext", goneMessage);
      FakeFactory cdp = new FakeFactory(List.of(Map.of("Target.disposeBrowserContext", gone)));
      ChromeCdpAdmin admin =
          new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

      ChromeCdpAdmin.DisposeOutcome outcome = admin.disposeBrowserContext(ENDPOINT, "CTX1");

      assertThat(outcome.status()).isEqualTo(ChromeCdpAdmin.DisposeOutcome.Status.ALREADY_GONE);
      assertThat(outcome.goneReason()).isEqualTo(gone.getMessage());
      assertThat(outcome.alreadyGone()).isTrue();
    }
  }

  @Test
  @DisplayName("disposeBrowserContext: any other error propagates as-is")
  void disposeBrowserContext_unrelatedError_propagates() {
    CdpCommandException failure =
        new CdpCommandException("Target.disposeBrowserContext", "something else went wrong");
    FakeFactory cdp = new FakeFactory(List.of(Map.of("Target.disposeBrowserContext", failure)));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    assertThatThrownBy(() -> admin.disposeBrowserContext(ENDPOINT, "CTX1")).isSameAs(failure);
  }

  @Test
  @DisplayName(
      "listBrowserContextIds: returns the non-default context ids; null tolerated as empty list;"
          + " goes through the probe factory")
  void listBrowserContextIds_returnsIdsNullTolerant() {
    FakeFactory probe =
        new FakeFactory(
            List.of(
                Map.of(
                    "Target.getBrowserContexts",
                    new ChromeCdpAdmin.GetBrowserContextsResult(List.of("CTX-A", "CTX-B"))),
                Map.of(
                    "Target.getBrowserContexts",
                    new ChromeCdpAdmin.GetBrowserContextsResult(null))));
    FakeFactory verb = new FakeFactory(List.of());
    ChromeCdpAdmin admin =
        new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), verb, probe);

    assertThat(admin.listBrowserContextIds(ENDPOINT)).containsExactly("CTX-A", "CTX-B");
    assertThat(admin.listBrowserContextIds(ENDPOINT)).isEmpty();
    assertThat(probe.openedEndpoints).containsExactly(ENDPOINT, ENDPOINT);
    assertThat(verb.openedEndpoints).isEmpty();
  }

  @Test
  @DisplayName("countTargetsInContext: filters by browserContextId; null targetInfos → 0")
  void countTargetsInContext_filtersAndNullTolerant() {
    FakeFactory cdp =
        new FakeFactory(
            List.of(
                Map.of(
                    "Target.getTargets",
                    new ChromeCdpAdmin.GetTargetsResult(
                        List.of(
                            new ChromeCdpAdmin.TargetInfo("CTX1"),
                            new ChromeCdpAdmin.TargetInfo("CTX1"),
                            new ChromeCdpAdmin.TargetInfo("OTHER")))),
                Map.of("Target.getTargets", new ChromeCdpAdmin.GetTargetsResult(null))));
    ChromeCdpAdmin admin = new ChromeCdpAdmin(propertiesWithTunnelHost("kailash-tunnel"), cdp, cdp);

    assertThat(admin.countTargetsInContext(ENDPOINT, "CTX1")).isEqualTo(2L);
    assertThat(admin.countTargetsInContext(ENDPOINT, "CTX1")).isZero();
  }

  @Test
  @DisplayName("fetchVersionStatusCode: 2xx → returns the status code")
  void fetchVersionStatusCode_ok() throws IOException, InterruptedException {
    try (VersionServer server = VersionServer.serving(200)) {
      ChromeCdpAdmin admin =
          new ChromeCdpAdmin(
              propertiesWithTunnelHost("kailash-tunnel"),
              ep -> {
                throw new IllegalStateException("not expected");
              },
              ep -> {
                throw new IllegalStateException("not expected");
              });

      assertThat(admin.fetchVersionStatusCode(server.httpBase())).isEqualTo(200);
    }
  }

  @Test
  @DisplayName(
      "fetchVersionStatusCode: non-2xx → ChromeCdpAdminException,"
          + " message=\"/json/version HTTP <code>\"")
  void fetchVersionStatusCode_non2xx() throws IOException {
    try (VersionServer server = VersionServer.serving(500)) {
      ChromeCdpAdmin admin =
          new ChromeCdpAdmin(
              propertiesWithTunnelHost("kailash-tunnel"),
              ep -> {
                throw new IllegalStateException("not expected");
              },
              ep -> {
                throw new IllegalStateException("not expected");
              });

      assertThatThrownBy(() -> admin.fetchVersionStatusCode(server.httpBase()))
          .isInstanceOf(ChromeCdpAdmin.ChromeCdpAdminException.class)
          .hasMessage("/json/version HTTP 500");
    }
  }

  @Test
  @DisplayName(
      "fetchVersionStatusCode: connect failure → ChromeCdpAdminException, message prefix"
          + " \"/json/version probe failed: \"")
  void fetchVersionStatusCode_connectFailure() {
    ChromeCdpAdmin admin =
        new ChromeCdpAdmin(
            propertiesWithTunnelHost("kailash-tunnel"),
            ep -> {
              throw new IllegalStateException("not expected");
            },
            ep -> {
              throw new IllegalStateException("not expected");
            });

    assertThatThrownBy(() -> admin.fetchVersionStatusCode("http://127.0.0.1:1"))
        .isInstanceOf(ChromeCdpAdmin.ChromeCdpAdminException.class)
        .hasMessageContaining("/json/version probe failed: ");
  }

  private static final class VersionServer implements AutoCloseable {

    private final HttpServer server;

    private VersionServer(HttpServer server) {
      this.server = server;
    }

    static VersionServer serving(int status) throws IOException {
      HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext(
          "/json/version",
          exchange -> {
            byte[] body = "{\"Browser\":\"stub\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
          });
      server.start();
      return new VersionServer(server);
    }

    String httpBase() {
      return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
      server.stop(0);
    }
  }
}
