/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.chrome.ChromeConnection;
import com.wxcount.kailash.plugin.chrome.ChromeSlotSpec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChromeSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ChromeSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_ENDPOINT = "http://chrome-test:9222";

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void captureLogs() {
    driverLogger = (Logger) LoggerFactory.getLogger(ChromeSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void releaseLogs() {
    driverLogger.detachAppender(logEvents);
  }

  private static InstanceHandle chromeInstance() {
    return new InstanceHandle("chrome-1", "chrome", null, INSTANCE_ENDPOINT, null, null, null);
  }

  private static InstanceHandle chromeInstance(Map<String, String> attributes) {
    return new InstanceHandle(
        "chrome-1", "chrome", null, INSTANCE_ENDPOINT, null, null, attributes);
  }

  private static Slot slot(String slotId, String resourceName, SlotStatus status) {
    InstanceDescriptor descriptor =
        new InstanceDescriptor(
            "chrome-1", "chrome", null, INSTANCE_ENDPOINT, null, true, 0L, 50, null);
    return new Slot(
        slotId,
        "chrome",
        resourceName,
        null,
        null,
        null,
        status,
        null,
        null,
        null,
        null,
        descriptor);
  }

  private static Slot slotForAcquire(String slotId) {
    return slot(slotId, "ctx-" + slotId, SlotStatus.ALLOCATED);
  }

  private static ShellRequest shell(Slot slot, ChromeSlotSpec spec) {
    return shell(slot, spec, chromeInstance(), null);
  }

  private static ShellRequest shell(
      Slot slot, ChromeSlotSpec spec, InstanceHandle instance, String tenantId) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(
            null,
            spec.precreateResource(),
            spec.requestedCredentials(),
            spec.version(),
            null,
            spec.proxyPort()),
        instance,
        null,
        tenantId);
  }

  private static InstanceHandle chromeInstanceWithAllowlist(String allowlistJson) {
    return chromeInstance(Map.of(ChromeSlotDriver.PROXY_PORT_ALLOWLIST_ATTRIBUTE, allowlistJson));
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(null, null, null, null, null, null),
        chromeInstance());
  }

  private static ShellRequest shell(Slot slot, InstanceHandle instance) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(null, null, null, null, null, null),
        instance);
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ChromeConnection("http", "chrome-test", 9222, "/api/slots/" + slot.slotId() + "/cdp"),
        chromeInstance());
  }

  private static final class RecordingCatalog implements InstanceCatalog {
    final List<String> required = new ArrayList<>();

    @Override
    public InstanceHandle require(String category, String name) {
      required.add(category + ":" + name);
      return chromeInstance();
    }

    @Override
    public Optional<InstanceHandle> find(String category, String name) {
      return Optional.of(chromeInstance());
    }

    @Override
    public List<InstanceHandle> list(String category) {
      return List.of(chromeInstance());
    }
  }

  private static ChromePluginProperties propertiesWith(String publicBaseUrl) {
    ChromePluginProperties properties = new ChromePluginProperties();
    properties.setPublicBaseUrl(publicBaseUrl);
    return properties;
  }

  private static ChromeSlotDriver newDriver(
      InstanceCatalog catalog, ChromePluginProperties properties, ChromeCdpAdmin admin) {
    return new ChromeSlotDriver(catalog, properties, admin);
  }

  private static ChromeCdpAdmin.DisposeOutcome gone(String reason) {
    return new ChromeCdpAdmin.DisposeOutcome(
        ChromeCdpAdmin.DisposeOutcome.Status.ALREADY_GONE, reason);
  }

  private static ChromeCdpAdmin.DisposeOutcome disposed() {
    return new ChromeCdpAdmin.DisposeOutcome(ChromeCdpAdmin.DisposeOutcome.Status.DISPOSED, null);
  }

  @Test
  @DisplayName("constants: categoryId=chrome, maxCapacity=50, no admin credentials, no versions")
  void constants_lockedContract() {
    ChromeSlotDriver driver =
        new ChromeSlotDriver(
            new RecordingCatalog(), new ChromePluginProperties(), mock(ChromeCdpAdmin.class));
    assertThat(driver.categoryId()).isEqualTo("chrome");
    assertThat(driver.maxCapacity()).isEqualTo(50);
    assertThat(driver.requiresAdminCredentials()).isFalse();
    assertThat(driver.supportedVersions()).isEmpty();
    assertThat(driver.requiresInstances()).isTrue();
    driver.prepareInstance(chromeInstance());
  }

  @Test
  @DisplayName("acquire: createShell(endpoint, proxyPort) -> four-arg result")
  void acquire_happyPath_sequenceAndFourArgResult() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, null)).thenReturn("CTX1");
    RecordingCatalog catalog = new RecordingCatalog();
    ChromeSlotDriver driver =
        newDriver(catalog, propertiesWith("http://kailash-test:18080"), admin);

    AcquireResult result = driver.acquire(shell(slotForAcquire("slot-1"), new ChromeSlotSpec()));

    verify(admin).createShell(INSTANCE_ENDPOINT, null);
    assertThat(catalog.required).isEmpty();
    assertThat(result.credentials()).isNull();
    assertThat(result.resourceName()).isEqualTo("CTX1");

    assertThat(result.connection()).isInstanceOf(ChromeConnection.class);
    ChromeConnection connection = (ChromeConnection) result.connection();
    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("kailash-test");
    assertThat(connection.port()).isEqualTo(18080);
    assertThat(connection.path()).isEqualTo("/api/slots/slot-1/cdp");
    assertThat(connection.deriveUrls(null).get("http"))
        .isEqualTo("http://kailash-test:18080/api/slots/slot-1/cdp");
  }

  @Test
  @DisplayName("acquire endpoint: instance attributes public_base_url wins over the global config")
  void endpointPrefersInstanceAttribute() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, null)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    InstanceHandle instance =
        chromeInstance(Map.of(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, "http://agent-a:18081"));

    AcquireResult result = driver.acquire(shell(slotForAcquire("slot-ep1"), instance));

    assertThat(((ChromeConnection) result.connection()).host()).isEqualTo("agent-a");
    assertThat(((ChromeConnection) result.connection()).port()).isEqualTo(18081);
    assertThat(((ChromeConnection) result.connection()).path())
        .isEqualTo("/api/slots/slot-ep1/cdp");
  }

  @Test
  @DisplayName(
      "acquire endpoint: missing attribute/blank value falls back to global publicBaseUrl"
          + " (LOCAL behavior unchanged)")
  void endpointFallsBackToGlobalDefault() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, null)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);

    AcquireResult withoutAttribute =
        driver.acquire(shell(slotForAcquire("slot-ep2"), chromeInstance()));

    AcquireResult blankAttribute =
        driver.acquire(
            shell(
                slotForAcquire("slot-ep3"),
                chromeInstance(Map.of(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, " "))));

    assertThat(((ChromeConnection) withoutAttribute.connection()).host()).isEqualTo("kailash-test");
    assertThat(((ChromeConnection) blankAttribute.connection()).host()).isEqualTo("kailash-test");
    assertThat(((ChromeConnection) withoutAttribute.connection()).path())
        .isEqualTo("/api/slots/slot-ep2/cdp");
    assertThat(((ChromeConnection) blankAttribute.connection()).path())
        .isEqualTo("/api/slots/slot-ep3/cdp");
  }

  @Test
  @DisplayName(
      "acquire step-2 failure: ShellBuildException carries the half-built contextId → disposes it"
          + " and rethrows the original")
  void acquire_step2Failure_disposesHalfBuiltContextAndRethrows() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    RuntimeException boom = new IllegalStateException("createTarget exploded");
    doThrow(new ChromeCdpAdmin.ShellBuildException("CTX1", boom))
        .when(admin)
        .createShell(INSTANCE_ENDPOINT, null);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kb:1"), admin);

    assertThatThrownBy(() -> driver.acquire(shell(slotForAcquire("slot-1"), new ChromeSlotSpec())))
        .isSameAs(boom);

    verify(admin).disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1");
  }

  @Test
  @DisplayName("acquire cleanup failure: warn only, original exception still propagates")
  void acquire_cleanupFailure_doesNotMaskOriginal() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    RuntimeException boom = new IllegalStateException("createTarget exploded");
    RuntimeException cleanupFailure = new IllegalStateException("dispose also failed");
    doThrow(new ChromeCdpAdmin.ShellBuildException("CTX1", boom))
        .when(admin)
        .createShell(INSTANCE_ENDPOINT, null);
    doThrow(cleanupFailure).when(admin).disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kb:1"), admin);

    assertThatThrownBy(() -> driver.acquire(shell(slotForAcquire("slot-1"), new ChromeSlotSpec())))
        .isSameAs(boom);
    verify(admin).disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1");
  }

  @Test
  @DisplayName("acquire step-1 failure: no context built yet, no cleanup call, rethrow")
  void acquire_step1Failure_nothingToDispose() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    RuntimeException boom = new IllegalStateException("createBrowserContext exploded");
    when(admin.createShell(INSTANCE_ENDPOINT, null)).thenThrow(boom);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kb:1"), admin);

    assertThatThrownBy(() -> driver.acquire(shell(slotForAcquire("slot-1"), new ChromeSlotSpec())))
        .isSameAs(boom);
    verify(admin, never()).disposeBrowserContext(eq(INSTANCE_ENDPOINT), eq("CTX1"));
  }

  @Test
  @DisplayName(
      "acquire: proxyPort set + wildcard allowlist → passed through to Admin (socks5 +"
          + " <-loopback> assembly pinned in the Admin UT)")
  void acquire_withProxyPort_passesProxyPortToAdmin() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, 11081)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setCallerApp("kailash-it");
    spec.setCallerRun("ut");
    spec.setProxyPort(11081);
    ShellRequest request =
        shell(
            slotForAcquire("slot-p1"), spec, chromeInstanceWithAllowlist("{\"*\": [11081]}"), null);

    driver.acquire(request);

    verify(admin).createShell(INSTANCE_ENDPOINT, 11081);
  }

  @Test
  @DisplayName(
      "acquire: proxyPort absent → null passed, allowlist gate not consulted (direct connection"
          + " needs no allowlist; empty means direct, unchanged)")
  void acquire_withoutProxyPort_nullProxyPort() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, null)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setCallerApp("kailash-it");
    spec.setCallerRun("ut");

    driver.acquire(shell(slotForAcquire("slot-p2"), spec));

    verify(admin).createShell(eq(INSTANCE_ENDPOINT), isNull());
  }

  @Test
  @DisplayName(
      "acquire proxyPort gate: no proxy-port-allowlist attribute → 400 SPEC_FIELD_INVALID"
          + " (fail-closed, before any admin call)")
  void acquire_proxyPort_noAllowlistAttribute_400() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slotForAcquire("slot-m1"), spec, chromeInstance(), "tenant-default")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("proxyPort=16410")
        .hasMessageContaining("tenant-default")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName(
      "acquire proxyPort gate: tenant listed and port listed → createShell receives the port")
  void acquire_proxyPort_tenantAndPortListed_passes() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, 16410)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    driver.acquire(
        shell(
            slotForAcquire("slot-m2"),
            spec,
            chromeInstanceWithAllowlist("{\"tenant-default\": [16410]}"),
            "tenant-default"));

    verify(admin).createShell(INSTANCE_ENDPOINT, 16410);
  }

  @Test
  @DisplayName("acquire proxyPort gate: tenant listed but port not in its array → 400")
  void acquire_proxyPort_portNotListed_400() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16411);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        slotForAcquire("slot-m3"),
                        spec,
                        chromeInstanceWithAllowlist("{\"tenant-default\": [16410]}"),
                        "tenant-default")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("proxyPort=16411")
        .hasMessageContaining("tenant-default")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName("acquire proxyPort gate: other tenant borrowing another tenant's entry → 400")
  void acquire_proxyPort_tenantNotListed_400() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        slotForAcquire("slot-m4"),
                        spec,
                        chromeInstanceWithAllowlist("{\"tenant-default\": [16410]}"),
                        "tenant-evil")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("proxyPort=16410")
        .hasMessageContaining("tenant-evil")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName(
      "acquire proxyPort gate: null tenantId (platform) consults the wildcard key only;"
          + " tenant-only allowlist → 400")
  void acquire_proxyPort_nullTenantNoWildcard_400() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        slotForAcquire("slot-m5"),
                        spec,
                        chromeInstanceWithAllowlist("{\"tenant-default\": [16410]}"),
                        null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("proxyPort=16410")
        .hasMessageContaining("tenantId=null")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName(
      "acquire proxyPort gate: null tenantId + wildcard key listed → passes (platform explicit"
          + " opt-in)")
  void acquire_proxyPort_nullTenantWildcardListed_passes() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.createShell(INSTANCE_ENDPOINT, 16410)).thenReturn("CTX1");
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    driver.acquire(
        shell(
            slotForAcquire("slot-m6"),
            spec,
            chromeInstanceWithAllowlist("{\"*\": [16410]}"),
            null));

    verify(admin).createShell(INSTANCE_ENDPOINT, 16410);
  }

  @Test
  @DisplayName(
      "acquire proxyPort gate: malformed allowlist JSON → 400 INVALID_ARGUMENT (registration"
          + " data corruption)")
  void acquire_proxyPort_malformedAllowlist_400() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kailash-test:18080"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setProxyPort(16410);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        slotForAcquire("slot-m7"),
                        spec,
                        chromeInstanceWithAllowlist("not-json"),
                        "tenant-default")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("proxy-port-allowlist")
        .hasMessageContaining("not valid JSON")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName("acquire without bound instance: InternalErrorException before any admin call")
  void acquire_noBoundInstance_failsFastWithoutConnection() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), propertiesWith("http://kb:1"), admin);
    Slot orphan =
        new Slot(
            "slot-9",
            "chrome",
            "ctx-slot-9",
            null,
            null,
            null,
            SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        orphan.slotId(),
                        orphan.resourceName(),
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no bound instance");
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName(
      "acquire guard: requestedCredentials non-null → 400 INVALID_ARGUMENT (fail-fast before"
          + " instance resolution/Admin)")
  void acquire_rejectsRequestedCredentials() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    RecordingCatalog catalog = new RecordingCatalog();
    ChromeSlotDriver driver = newDriver(catalog, propertiesWith("http://kb:1"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(slotForAcquire("slot-g1"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
    assertThat(catalog.required).isEmpty();
  }

  @Test
  @DisplayName(
      "acquire guard: precreateResource non-null → 400 INVALID_ARGUMENT (fail-fast before"
          + " instance resolution/Admin)")
  void acquire_rejectsPrecreateResourceOverride() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    RecordingCatalog catalog = new RecordingCatalog();
    ChromeSlotDriver driver = newDriver(catalog, propertiesWith("http://kb:1"), admin);
    ChromeSlotSpec spec = new ChromeSlotSpec();
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> driver.acquire(shell(slotForAcquire("slot-g2"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
    verifyNoInteractions(admin);
    assertThat(catalog.required).isEmpty();
  }

  @Test
  @DisplayName("deprovision: disposeBrowserContext(resourceName) via Admin")
  void deprovision_disposesContext() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1")).thenReturn(disposed());
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    driver.deprovision(shell(slot("slot-1", "CTX1", SlotStatus.PROVISIONED)));

    verify(admin).disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1");
  }

  @Test
  @DisplayName(
      "deprovision idempotent: ALREADY_GONE outcome → success (the three message variants"
          + " are pinned in the Admin UT)")
  void deprovision_missingContextIdempotent_success() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1"))
        .thenReturn(
            gone(
                "CDP command Target.disposeBrowserContext failed: Failed to find context with id"
                    + " ABCD"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    driver.deprovision(shell(slot("slot-1", "CTX1", SlotStatus.PROVISIONED)));

    verify(admin).disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1");
  }

  @Test
  @DisplayName("deprovision unrelated error: propagates")
  void deprovision_unrelatedError_propagates() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    TransientCdpClient.CdpCommandException failure =
        new TransientCdpClient.CdpCommandException(
            "Target.disposeBrowserContext", "something else went wrong");
    when(admin.disposeBrowserContext(INSTANCE_ENDPOINT, "CTX1")).thenThrow(failure);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    assertThatThrownBy(
            () -> driver.deprovision(shell(slot("slot-1", "CTX1", SlotStatus.PROVISIONED))))
        .isSameAs(failure);
  }

  @Test
  @DisplayName("probeHealth: >=1 target in context -> UP with contextId and count")
  void probeHealth_upWhenShellTargetPresent() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.countTargetsInContext(INSTANCE_ENDPOINT, "CTX1")).thenReturn(1L);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    ProbeResult.HealthProbe probe =
        driver.probeHealth(slot("slot-1", "CTX1", SlotStatus.PROVISIONED));

    assertThat(probe.slotId()).isEqualTo("slot-1");
    assertThat(probe.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(probe.healthDetail()).contains("UP").contains("CTX1").contains("targets=1");
    assertThat(probe.probedAt()).isNotNull();
  }

  @Test
  @DisplayName("probeHealth: context empty/missing -> DOWN with contextId and zero count")
  void probeHealth_downWhenContextEmpty() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.countTargetsInContext(INSTANCE_ENDPOINT, "CTX1")).thenReturn(0L);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    ProbeResult.HealthProbe probe =
        driver.probeHealth(slot("slot-1", "CTX1", SlotStatus.PROVISIONED));

    assertThat(probe.healthDetail()).contains("DOWN").contains("CTX1").contains("targets=0");
  }

  @Test
  @DisplayName("probeHealth: probe failure -> DOWN with reason (never throws)")
  void probeHealth_downOnConnectionFailure() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.countTargetsInContext(INSTANCE_ENDPOINT, "CTX1"))
        .thenThrow(new IllegalStateException("connection refused"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    ProbeResult.HealthProbe probe =
        driver.probeHealth(slot("slot-1", "CTX1", SlotStatus.PROVISIONED));

    assertThat(probe.healthDetail()).contains("DOWN").contains("connection refused");
  }

  @Test
  @DisplayName("probeStats: docCount = targets in context, extra carries contextId/targetCount")
  void probeStats_countsTargetsInContext() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.countTargetsInContext(INSTANCE_ENDPOINT, "CTX1")).thenReturn(2L);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    ProbeResult.StatsProbe stats =
        driver.probeStats(slot("slot-1", "CTX1", SlotStatus.PROVISIONED));

    assertThat(stats.slotId()).isEqualTo("slot-1");
    assertThat(stats.docCount()).isEqualTo(2L);
    assertThat(stats.extra()).containsEntry("contextId", "CTX1").containsEntry("targetCount", 2L);
  }

  @Test
  @DisplayName("probeStats: probe failure -> -1/unknown/empty extra (never throws)")
  void probeStats_failurePlaceholder() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.countTargetsInContext(INSTANCE_ENDPOINT, "CTX1"))
        .thenThrow(new IllegalStateException("connection refused"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    ProbeResult.StatsProbe stats =
        driver.probeStats(slot("slot-1", "CTX1", SlotStatus.PROVISIONED));

    assertThat(stats.docCount()).isEqualTo(-1L);
    assertThat(stats.sizeBytes()).isEqualTo("unknown");
    assertThat(stats.extra()).isEmpty();
  }

  @Test
  @DisplayName("probeHealth: instance not registered -> BadRequestException propagates")
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("chrome", "chrome-1"))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance chrome/chrome-1 is not declared in this agent's configuration"));
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver = newDriver(catalog, new ChromePluginProperties(), admin);

    assertThatThrownBy(() -> driver.probeHealth(slot("slot-1", "CTX1", SlotStatus.PROVISIONED)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName("probeStats: instance not registered -> BadRequestException propagates")
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("chrome", "chrome-1"))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance chrome/chrome-1 is not declared in this agent's configuration"));
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver = newDriver(catalog, new ChromePluginProperties(), admin);

    assertThatThrownBy(() -> driver.probeStats(slot("slot-1", "CTX1", SlotStatus.PROVISIONED)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verifyNoInteractions(admin);
  }

  @Test
  @DisplayName("provision: null payload no-op (no admin call), non-null payload unsupported")
  void provision_seedSemantics() {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);
    Slot slot = slot("slot-1", "CTX1", SlotStatus.ALLOCATED);

    driver.provision(seedReq(slot), null);
    verifyNoInteractions(admin);

    SeedPayload contractViolation = new SeedPayload() {};
    assertThatThrownBy(() -> driver.provision(seedReq(slot), contractViolation))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support")
        .hasMessageContaining("seed");
  }

  @Test
  @DisplayName("design-unsupported verbs: snapshot/restore/probeLogs throw without Task-8 wording")
  void designUnsupportedVerbs_throwWithoutTask8Wording() {
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), mock(ChromeCdpAdmin.class));
    Slot slot = slot("slot-1", "CTX1", SlotStatus.PROVISIONED);
    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support")
        .hasMessageNotContaining("Task 8");
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "snap"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support")
        .hasMessageNotContaining("Task 8");
    assertThatThrownBy(() -> driver.probeLogs(shell(slot), 0, 10, null))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support")
        .hasMessageNotContaining("Task 8");
  }

  @Test
  @DisplayName("probeInstanceHealth: fetchVersion failure -> down with reason (never throws)")
  void probeInstanceHealth_unreachable_downWithDetail() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode("http://127.0.0.1:1"))
        .thenThrow(
            new ChromeCdpAdmin.ChromeCdpAdminException(
                "/json/version probe failed: java.net.ConnectException: refused"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    InstanceHealth health =
        driver.probeInstanceHealth(
            new InstanceHandle(
                "e2e-chrome-unreachable", "chrome", null, "http://127.0.0.1:1", null, null, null));

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("/json/version").contains("failed");
    assertThat(health.discoveredContexts()).isEmpty();

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains("e2e-chrome-unreachable")
        .contains("/json/version");
  }

  @Test
  @DisplayName(
      "probeInstanceHealth: 2xx -> listBrowserContextIds fills discoveredContexts"
          + " (reconciliation data source)")
  void probeInstanceHealth_fillsDiscoveredContexts() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT)).thenReturn(200);
    when(admin.listBrowserContextIds(INSTANCE_ENDPOINT)).thenReturn(List.of("CTX-A", "CTX-B"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    InstanceHealth health = driver.probeInstanceHealth(chromeInstance());

    assertThat(health.up()).isTrue();
    assertThat(health.detail())
        .contains("/json/version")
        .contains("200")
        .contains("browserContexts=2");
    assertThat(health.discoveredContexts()).containsExactlyInAnyOrder("CTX-A", "CTX-B");
  }

  @Test
  @DisplayName("probeInstanceHealth: up but getBrowserContexts fails -> down (atomic probe)")
  void probeInstanceHealth_contextsFailure_down() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT)).thenReturn(200);
    when(admin.listBrowserContextIds(INSTANCE_ENDPOINT))
        .thenThrow(new IllegalStateException("ws handshake refused"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    InstanceHealth health = driver.probeInstanceHealth(chromeInstance());

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("getBrowserContexts").contains("ws handshake refused");
    assertThat(health.discoveredContexts()).isEmpty();

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains("chrome-1")
        .contains("ws handshake refused");
    assertThat(warns.get(0).getThrowableProxy()).isNotNull();
  }

  @Test
  @DisplayName("probeInstanceHealth: empty browserContextIds -> up with empty discovered set")
  void probeInstanceHealth_emptyContexts_upWithEmptySet() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT)).thenReturn(200);
    when(admin.listBrowserContextIds(INSTANCE_ENDPOINT)).thenReturn(List.of());
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    InstanceHealth health = driver.probeInstanceHealth(chromeInstance());

    assertThat(health.up()).isTrue();
    assertThat(health.discoveredContexts()).isEmpty();
  }

  @Test
  @DisplayName(
      "probeInstanceHealth: interrupted -> down(\"/json/version probe interrupted\") + restores"
          + " the interrupt flag")
  void probeInstanceHealth_interrupted_downAndRestoresFlag() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT)).thenThrow(new InterruptedException());
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);
    assertThat(Thread.interrupted()).isFalse();

    InstanceHealth health = driver.probeInstanceHealth(chromeInstance());

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).isEqualTo("/json/version probe interrupted");
    assertThat(Thread.interrupted()).isTrue();

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains("chrome-1")
        .contains("interrupted");
  }

  @Test
  @DisplayName("probeInstanceHealth: fetchVersion BadRequestException -> propagates (never down)")
  void probeInstanceHealth_badRequestInFetchVersion_propagates() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT, "chrome instance registration data corrupted"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    assertThatThrownBy(() -> driver.probeInstanceHealth(chromeInstance()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  @DisplayName("probeInstanceHealth: getBrowserContexts BadRequestException -> propagates")
  void probeInstanceHealth_badRequestInContexts_propagates() throws InterruptedException {
    ChromeCdpAdmin admin = mock(ChromeCdpAdmin.class);
    when(admin.fetchVersionStatusCode(INSTANCE_ENDPOINT)).thenReturn(200);
    when(admin.listBrowserContextIds(INSTANCE_ENDPOINT))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT, "chrome instance registration data corrupted"));
    ChromeSlotDriver driver =
        newDriver(new RecordingCatalog(), new ChromePluginProperties(), admin);

    assertThatThrownBy(() -> driver.probeInstanceHealth(chromeInstance()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  void probeStats_slotWithoutBoundInstance_throwsInternalError() {
    Slot legacy =
        new Slot(
            "slot-legacy",
            "chrome",
            null,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(
            () ->
                newDriver(
                        new RecordingCatalog(),
                        propertiesWith("http://kailash-test:18080"),
                        mock(ChromeCdpAdmin.class))
                    .probeStats(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }
}
