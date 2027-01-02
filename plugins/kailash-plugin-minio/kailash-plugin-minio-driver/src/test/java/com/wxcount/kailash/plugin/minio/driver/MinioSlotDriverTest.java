/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.minio.InMemorySnapshotStore;
import com.wxcount.kailash.plugin.minio.MinioConnection;
import com.wxcount.kailash.plugin.minio.MinioSeedPayload;
import com.wxcount.kailash.plugin.minio.MinioSeedSpec;
import com.wxcount.kailash.plugin.minio.MinioSlotSpec;
import com.wxcount.kailash.plugin.minio.MinioSpecTranslator;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import io.minio.messages.ListAllMyBucketsResult.Bucket;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MinioSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(MinioSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-minio";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "minio",
          null,
          "http://ut:9000",
          null,
          new SlotCredentials("root", "root-secret", null),
          Map.of());

  private static final InstanceDescriptor INSTANCE =
      new InstanceDescriptor(
          INSTANCE_NAME, "minio", null, "http://ut:9000", null, true, 0L, 1, null);

  private MinioClient dataClient;
  private MinioAdminClient adminClient;
  private InstanceCatalog catalog;
  private MinioSlotDriver driver;
  private InMemoryCredentialGroupMembership groupMembership;
  private CredentialGroupMembership shellMembership;

  private InMemorySnapshotStore snapshotStore;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void setUp() throws io.minio.errors.MinioException {
    dataClient = mock(MinioClient.class);

    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(true);
    adminClient = mock(MinioAdminClient.class);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("minio", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    snapshotStore = new InMemorySnapshotStore();
    groupMembership = new InMemoryCredentialGroupMembership();
    driver = newDriver(new MinioPluginProperties());
    driverLogger = (Logger) LoggerFactory.getLogger(MinioSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  private MinioSlotDriver newDriver(MinioPluginProperties props) {
    shellMembership = groupMembership;
    return new MinioSlotDriver(
        catalog,
        groupMembership,
        props,
        snapshotStore,
        handle -> dataClient,
        handle -> adminClient);
  }

  private MinioSlotDriver newDriver(
      com.wxcount.kailash.sdk.slot.CredentialGroupMembership groupMembership) {
    shellMembership = groupMembership;
    return new MinioSlotDriver(
        catalog,
        groupMembership,
        new MinioPluginProperties(),
        snapshotStore,
        handle -> dataClient,
        handle -> adminClient);
  }

  @Test
  void acquire_newGroupWithoutInstanceAdminCredentials_usesNullAccessKey() throws Exception {
    InstanceHandle noAdmin =
        new InstanceHandle(INSTANCE_NAME, "minio", null, "http://ut:9000", null, null, Map.of());
    when(catalog.require("minio", INSTANCE_NAME)).thenReturn(noAdmin);
    MinioSlotDriver noAdminDriver = newDriver(new MinioPluginProperties());
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("group-user", "group-pass", null));
    groupMembership.defineGroup(1L, "group-user", "group-pass", null);

    AcquireResult result =
        noAdminDriver.acquire(
            new ShellRequest(
                "slot-no-admin",
                spec.resourceName("slot-no-admin"),
                null,
                MinioSpecTranslator.toShellSpec(spec),
                noAdmin,
                null,
                null,
                1L));

    assertThat(result.credentials().username()).isEqualTo("group-user");
  }

  @Test
  void acquire_sharedGroupWithoutRequestedCredentials_usesGeneratedJoinPassword() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(eq(42L), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    MinioSlotDriver sharedDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    AcquireResult result =
        sharedDriver.acquire(
            new ShellRequest(
                "slot-shared-generated",
                spec.resourceName("slot-shared-generated"),
                null,
                MinioSpecTranslator.toShellSpec(spec),
                INSTANCE_HANDLE,
                null,
                null,
                42L));

    assertThat(result.credentials()).isEqualTo(new SlotCredentials("shared", "secret", null));
    verify(membership).confirm(eq(42L), eq("slot-shared-generated"), eq("secret"), anyString());
  }

  @Test
  void categoryId_isMinio() {
    assertThat(driver.categoryId()).isEqualTo("minio");
  }

  @Test
  void maxCapacity_configurableViaProperties() {
    assertThat(driver.maxCapacity()).isEqualTo(100);
    MinioPluginProperties props = new MinioPluginProperties();
    props.setMaxCapacity(500);
    assertThat(newDriver(props).maxCapacity()).isEqualTo(500);
  }

  @Test
  void validateInstanceDeclaration_endpointWithPath_throwsBadRequest() {
    assertThatThrownBy(
            () ->
                driver.validateInstanceDeclaration(
                    handleWithEndpoint("http://127.0.0.1:9000/prefix")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (path: no path allowed),"
                + " instance=ut-minio, got=http://127.0.0.1:9000/prefix");
  }

  @Test
  void validateInstanceDeclaration_bareEndpoint_doesNotThrow() {
    assertThatCode(
            () -> driver.validateInstanceDeclaration(handleWithEndpoint("http://127.0.0.1:9000")))
        .doesNotThrowAnyException();
    verifyNoInteractions(dataClient, adminClient);
  }

  @Test
  void acquire_shellRequestWithoutInstance_throwsInternalError() throws Exception {
    Slot slot = newSlot("slot-no-instance");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        MinioSpecTranslator.toShellSpec(spec),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(adminClient, never()).addCannedPolicy( anyString(), anyString());

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

  }

  @Test
  void probeInstanceHealth_healthLiveOk_returnsUp() throws Exception {
    List<String> paths = new CopyOnWriteArrayList<>();
    HttpServer server = startLivenessServer(200, paths);
    try {
      MinioSlotDriver liveDriver = newDriverWithEndpoint();

      assertThat(liveDriver.probeInstanceHealth(liveHandle(server)).up()).isTrue();
      assertThat(liveDriver.probeInstanceHealth(liveHandle(server)).detail())
          .contains("health/live ok");
    } finally {
      server.stop(0);
    }

    assertThat(paths).containsExactly("/minio/health/live", "/minio/health/live");
  }

  @Test
  void probeInstanceHealth_healthLiveNon200_returnsDown() throws Exception {
    HttpServer server = startLivenessServer(503, new CopyOnWriteArrayList<>());
    try {
      MinioSlotDriver liveDriver = newDriverWithEndpoint();

      InstanceHealth health = liveDriver.probeInstanceHealth(liveHandle(server));
      assertThat(health.up()).isFalse();
      assertThat(health.detail()).contains("health/live HTTP 503");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void probeInstanceHealth_connectionFailure_returnsDownAndWarns() throws Exception {

    int deadPort;
    HttpServer portHolder = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    try {
      deadPort = portHolder.getAddress().getPort();
    } finally {
      portHolder.stop(0);
    }
    InstanceHandle deadHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "minio",
            null,
            "http://127.0.0.1:" + deadPort,
            null,
            new SlotCredentials("root", "root-secret", null),
            Map.of());
    MinioSlotDriver deadDriver = newDriverWithEndpoint();

    InstanceHealth health = deadDriver.probeInstanceHealth(deadHandle);
    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("health/live failed");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).isNotEmpty();
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME);
  }

  @Test
  void probeInstanceHealth_malformedEndpoint_propagatesBadRequest() {
    InstanceHandle broken =
        new InstanceHandle(
            INSTANCE_NAME,
            "minio",
            null,
            "ht tp://bad url",
            null,
            new SlotCredentials("root", "root-secret", null),
            Map.of());

    assertThatThrownBy(() -> driver.probeInstanceHealth(broken))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void probeInstanceHealth_nonHttpSchemeEndpoint_propagatesBadRequest() {
    InstanceHandle ftp =
        new InstanceHandle(
            INSTANCE_NAME,
            "minio",
            null,
            "ftp://127.0.0.1:9000",
            null,
            new SlotCredentials("root", "root-secret", null),
            Map.of());

    assertThatThrownBy(() -> driver.probeInstanceHealth(ftp))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (scheme: must be lowercase http or https),"
                + " instance=ut-minio, got=ftp://127.0.0.1:9000");
  }

  @Test
  void probeInstanceHealth_endpointWithPath_propagatesBadRequest() {
    assertThatThrownBy(
            () -> driver.probeInstanceHealth(handleWithEndpoint("http://127.0.0.1:9000/prefix")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (path: no path allowed),"
                + " instance=ut-minio, got=http://127.0.0.1:9000/prefix");
  }

  @Test
  void probeInstanceHealth_endpointWithQuery_propagatesBadRequest() {
    assertThatThrownBy(
            () ->
                driver.probeInstanceHealth(handleWithEndpoint("http://127.0.0.1:9000?probe=true")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (query: no query allowed),"
                + " instance=ut-minio, got=http://127.0.0.1:9000?probe=true");
  }

  @Test
  void probeInstanceHealth_endpointWithEmptyQuery_propagatesBadRequest() {
    assertThatThrownBy(
            () -> driver.probeInstanceHealth(handleWithEndpoint("http://127.0.0.1:9000?")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (query: no query allowed),"
                + " instance=ut-minio, got=http://127.0.0.1:9000?");
  }

  @Test
  void probeInstanceHealth_endpointWithMultipleTrailingSlashes_propagatesBadRequest() {
    assertThatThrownBy(
            () -> driver.probeInstanceHealth(handleWithEndpoint("http://127.0.0.1:9000//")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (path: no path allowed),"
                + " instance=ut-minio, got=http://127.0.0.1:9000//");
  }

  @Test
  void probeInstanceHealth_nullEndpoint_propagatesBadRequest() {
    assertThatThrownBy(() -> driver.probeInstanceHealth(handleWithEndpoint(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(
            "minio endpoint must be bare http(s) URL (blank: empty),"
                + " instance=ut-minio, got=null");
  }

  @Test
  void probeInstanceHealth_bareEndpointWithTrailingSlash_usesSingleLivenessPath() throws Exception {
    List<String> paths = new CopyOnWriteArrayList<>();
    HttpServer server = startLivenessServer(200, paths);
    try {
      MinioSlotDriver liveDriver = newDriverWithEndpoint();
      InstanceHandle handle =
          handleWithEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/");

      assertThat(liveDriver.probeInstanceHealth(handle).up()).isTrue();
      assertThat(paths).containsExactly("/minio/health/live");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void probeInstanceHealth_interrupted_restoresFlagAndDownWithWarn() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/minio/health/live",
        exchange -> {
          try {
            Thread.sleep(1500);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          try {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
          } catch (Exception e) {

          }
        });
    server.start();
    try {
      MinioSlotDriver slowDriver = newDriverWithEndpoint();
      assertThat(Thread.interrupted()).isFalse();

      Thread.currentThread().interrupt();
      InstanceHealth health = slowDriver.probeInstanceHealth(liveHandle(server));

      assertThat(health.up()).isFalse();
      assertThat(health.detail()).contains("interrupted");
      assertThat(Thread.interrupted()).isTrue();

      List<ILoggingEvent> warns =
          logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
      assertThat(warns).hasSize(1);
      assertThat(warns.get(0).getFormattedMessage())
          .contains("instance probe failed")
          .contains(INSTANCE_NAME)
          .contains("interrupted");
      assertThat(warns.get(0).getThrowableProxy()).isNotNull();
    } finally {
      Thread.interrupted();
      server.stop(0);
    }
  }

  @Test
  void probeInstanceHealth_doesNotTouchDataClient() throws Exception {
    HttpServer server = startLivenessServer(200, new CopyOnWriteArrayList<>());
    try {
      MinioSlotDriver liveDriver = newDriverWithEndpoint();
      liveDriver.probeInstanceHealth(liveHandle(server));
    } finally {
      server.stop(0);
    }
    verifyNoInteractions(dataClient, adminClient);
  }

  private static HttpServer startLivenessServer(int statusCode, List<String> paths)
      throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/minio/health/live",
        exchange -> {
          paths.add(exchange.getRequestURI().getPath());
          exchange.sendResponseHeaders(statusCode, -1);
          exchange.close();
        });
    server.start();
    return server;
  }

  private static String endpointOf(HttpServer server) {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  private static InstanceHandle liveHandle(HttpServer server) {
    return handleWithEndpoint(endpointOf(server));
  }

  private static InstanceHandle handleWithEndpoint(String endpoint) {
    return new InstanceHandle(
        INSTANCE_NAME,
        "minio",
        null,
        endpoint,
        null,
        new SlotCredentials("root", "root-secret", null),
        Map.of());
  }

  private MinioSlotDriver newDriverWithEndpoint() {
    return new MinioSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new MinioPluginProperties(),
        snapshotStore,
        handle -> dataClient,
        handle -> adminClient);
  }

  @Test
  void dataClient_handleKeyRotation_rebuildsOnlyOnHandleChange() {
    AtomicInteger built = new AtomicInteger();
    MinioSlotDriver rotatingDriver =
        new MinioSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MinioPluginProperties(),
            snapshotStore,
            handle -> {
              built.incrementAndGet();
              return dataClient;
            },
            handle -> adminClient);

    rotatingDriver.probeHealth(slotWithInstance());
    rotatingDriver.probeHealth(slotWithInstance());
    assertThat(built.get()).as("same handle twice should build exactly once").isEqualTo(1);

    when(catalog.require("minio", INSTANCE_NAME))
        .thenReturn(
            new InstanceHandle(
                INSTANCE_NAME,
                "minio",
                null,
                "http://ut:9000",
                null,
                new SlotCredentials("root", "root-secret", null),
                Map.of()));
    rotatingDriver.probeHealth(slotWithInstance());
    assertThat(built.get())
        .as("equal-payload new record should hit the same cache key")
        .isEqualTo(1);

    when(catalog.require("minio", INSTANCE_NAME))
        .thenReturn(
            new InstanceHandle(
                INSTANCE_NAME,
                "minio",
                null,
                "http://ut-2:9000",
                null,
                new SlotCredentials("root", "root-secret", null),
                null));
    rotatingDriver.probeHealth(slotWithInstance());
    assertThat(built.get()).as("rotated handle (new endpoint) should rebuild").isEqualTo(2);
  }

  @Test
  void acquire_rejectsNonMinioSpec() throws Exception {
    Slot slot = newSlot("s-wrong");

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void acquire_defaultGroup_derivesNamesAndWritesPolicy() throws Exception {
    Slot slot = newSlot("slot-acquire-default");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    ArgumentCaptor<String> userCaptor = ArgumentCaptor.forClass(String.class);
    verify(adminClient)
        .addUser(
            userCaptor.capture(),
            eq(io.minio.admin.Status.ENABLED),
            anyString(),
            isNull(),
            isNull());
    verify(adminClient).setPolicy(eq(userCaptor.getValue()), eq(false), anyString());
    assertThat(userCaptor.getValue()).matches("ku-[0-9a-f]{8}");

    ArgumentCaptor<String> policyCaptor = ArgumentCaptor.forClass(String.class);
    verify(adminClient).addCannedPolicy(anyString(), policyCaptor.capture());
    String bucket = out.resourceName();
    assertThat(bucket).matches("kg-[0-9a-f]{8}-main");
    assertThat(policyCaptor.getValue())
        .contains("\"arn:aws:s3:::" + bucket + "\"", "\"arn:aws:s3:::" + bucket + "/*\"")
        .doesNotContain("\"*\"", "arn:aws:s3:::*");

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo(userCaptor.getValue());
    assertThat(out.credentials().token()).isNull();

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

  }

  @Test
  void acquire_precreateTrue_makesBucket() throws Exception {
    Slot slot = newSlot("slot-acquire-precreate");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setPrecreateResource(Boolean.TRUE);

    AcquireResult out = driver.acquire(shell(slot, spec));

    ArgumentCaptor<io.minio.MakeBucketArgs> bucketCaptor =
        ArgumentCaptor.forClass(io.minio.MakeBucketArgs.class);
    verify(dataClient).makeBucket(bucketCaptor.capture());
    assertThat(bucketCaptor.getValue().bucket()).isEqualTo(out.resourceName());
    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-main");

    assertThat(out.connection()).isInstanceOf(MinioConnection.class);
    MinioConnection connection = (MinioConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("ut");
    assertThat(connection.port()).isEqualTo(9000);
  }

  @Test
  void acquire_withSeed_defaultDoesNotCreateBucketOrPutObjects() throws Exception {
    Slot slot = newSlot("slot-acquire-seed");
    MinioSeedSpec seed =
        new MinioSeedSpec(List.of(new MinioSeedSpec.Entry("k1", "v1".getBytes(), "text/plain")));
    MinioSlotSpec spec = new MinioSlotSpec("main", seed);

    AcquireResult out = driver.acquire(shell(slot, spec));

    verify(dataClient, never()).bucketExists( any( io.minio.BucketExistsArgs.class));

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-main");
  }

  @Test
  void acquire_precreateDefaultFalse_noBucketNoObject() throws Exception {

    Slot slot = newSlot("slot-acquire-default");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    driver.acquire(shell(slot, spec));

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

    verify(dataClient, never()).bucketExists( any( io.minio.BucketExistsArgs.class));

  }

  @Test
  void acquire_sameCredentials_reusesGroup_andPolicyUnion() throws Exception {
    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);

    Slot slot1 = newSlot("slot-group-1");
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = driver.acquire(shell(slot1, spec1));
    Bucket firstBucket = mock(Bucket.class);
    when(firstBucket.name()).thenReturn(out1.resourceName());
    when(dataClient.listBuckets()).thenReturn(List.of(firstBucket));

    Slot slot2 = newSlot("slot-group-2");
    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult out2 = driver.acquire(shell(slot2, spec2));

    verify(adminClient, times(1))
        .addUser(eq("g-u"), any(io.minio.admin.Status.class), eq("g-p"), isNull(), isNull());

    ArgumentCaptor<String> policyCaptor = ArgumentCaptor.forClass(String.class);
    verify(adminClient, times(2)).addCannedPolicy(anyString(), policyCaptor.capture());
    String union = policyCaptor.getAllValues().get(1);
    assertThat(union)
        .contains("\"arn:aws:s3:::" + out1.resourceName() + "\"")
        .contains("\"arn:aws:s3:::" + out1.resourceName() + "/*\"")
        .contains("\"arn:aws:s3:::" + out2.resourceName() + "\"")
        .contains("\"arn:aws:s3:::" + out2.resourceName() + "/*\"");

    assertThat(out1.resourceName()).matches("kg-[0-9a-f]{8}-main");
    assertThat(out2.resourceName())
        .startsWith(out1.resourceName().substring(0, "kg-xxxxxxxx".length()));
    assertThat(out2.resourceName()).endsWith("-tenant-a");

    verify(adminClient, times(1))
        .setPolicy(eq(out1.credentials().username()), eq(false), anyString());
  }

  @Test
  void acquire_sameUsernameDifferentPassword_failsFast() throws Exception {
    SlotCredentials cred1 = new SlotCredentials("g-u", "g-p", null);
    SlotCredentials cred2 = new SlotCredentials("g-u", "other-p", null);

    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred1);
    driver.acquire(shell(newSlot("slot-group-a"), spec1));

    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred2);
    assertThatThrownBy(() -> driver.acquire(shell(newSlot("slot-group-b"), spec2)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("password does not match");
  }

  @Test
  void acquire_reusedGroupMissingInMemoryHex_backFillsFromStore() throws Exception {
    InMemoryCredentialGroupMembership sharedStore = new InMemoryCredentialGroupMembership();
    MinioSlotDriver first = newDriver(sharedStore);
    MinioSlotDriver second = newDriver(sharedStore);
    SlotCredentials cred = new SlotCredentials("g-shared", "g-p", null);

    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = first.acquire(shell(newSlot("slot-hex-bf-1"), spec1));

    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult out2 = second.acquire(shell(newSlot("slot-hex-bf-2"), spec2));

    assertThat(out1.resourceName()).matches("kg-[0-9a-f]{8}-main");
    assertThat(out2.resourceName())
        .as("reused group after restart must back-fill hex from store and keep the bucket prefix")
        .startsWith(out1.resourceName().substring(0, "kg-xxxxxxxx".length()))
        .endsWith("-tenant-a");
    verify(adminClient, times(1))
        .addUser(eq("g-shared"), any(io.minio.admin.Status.class), eq("g-p"), isNull(), isNull());
  }

  @Test
  void acquire_legacyGroupWithoutHexAnywhere_throwsSystemException() throws Exception {
    CredentialGroupMembership sharedStore = mock(CredentialGroupMembership.class);
    when(sharedStore.join(1L, "slot-legacy-hex", "g-p"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "g-legacy", "g-p", null, List.of()));
    MinioSlotDriver driver = newDriver(sharedStore);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("g-legacy", "g-p", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("slot-legacy-hex"), spec)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("missing group hex");
  }

  @Test
  void acquire_reusedGroupAfterRestart_policyKeepsSurvivingBucketArns() throws Exception {
    InMemoryCredentialGroupMembership sharedStore = new InMemoryCredentialGroupMembership();
    MinioSlotDriver first = newDriver(sharedStore);
    SlotCredentials cred = new SlotCredentials("g-shared", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = first.acquire(shell(newSlot("slot-rebuild-1"), spec1));

    MinioSlotDriver second = newDriver(sharedStore);
    Bucket survivor = mock(Bucket.class);
    when(survivor.name()).thenReturn(out1.resourceName());
    when(dataClient.listBuckets()).thenReturn(List.of(survivor));

    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult out2 = second.acquire(shell(newSlot("slot-rebuild-2"), spec2));

    ArgumentCaptor<String> policyCaptor = ArgumentCaptor.forClass(String.class);
    verify(adminClient, times(2)).addCannedPolicy(anyString(), policyCaptor.capture());
    String rewritten = policyCaptor.getAllValues().get(1);
    assertThat(rewritten)
        .as("policy rewrite after restart-reuse must keep surviving slot bucket ARNs")
        .contains("\"arn:aws:s3:::" + out1.resourceName() + "\"")
        .contains("\"arn:aws:s3:::" + out1.resourceName() + "/*\"")
        .contains("\"arn:aws:s3:::" + out2.resourceName() + "\"")
        .contains("\"arn:aws:s3:::" + out2.resourceName() + "/*\"");

    assertThat(out2.resourceName())
        .startsWith(out1.resourceName().substring(0, "kg-xxxxxxxx".length()))
        .endsWith("-tenant-a");
  }

  @Test
  void acquire_reusedGroupAfterRestart_scanFailure_failsFastBeforePolicyWrite() throws Exception {
    InMemoryCredentialGroupMembership sharedStore = new InMemoryCredentialGroupMembership();
    MinioSlotDriver first = newDriver(sharedStore);
    SlotCredentials cred = new SlotCredentials("g-shared", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = first.acquire(shell(newSlot("slot-rescan-fail-1"), spec1));

    MinioSlotDriver second = newDriver(sharedStore);
    when(dataClient.listBuckets()).thenThrow(new RuntimeException("instance unreachable"));
    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);

    assertThatThrownBy(() -> second.acquire(shell(newSlot("slot-rescan-fail-2"), spec2)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    ArgumentCaptor<String> polName = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> polJson = ArgumentCaptor.forClass(String.class);
    verify(adminClient, times(1)).addCannedPolicy(polName.capture(), polJson.capture());
    assertThat(polName.getValue())
        .isEqualTo("kp-" + out1.resourceName().substring("kg-".length(), "kg-".length() + 8));
    assertThat(polJson.getValue()).contains("\"arn:aws:s3:::" + out1.resourceName() + "\"");
  }

  @Test
  void acquire_requestedCredentialsForeignUserConflict_badRequest() throws Exception {

    when(adminClient.listUsers())
        .thenReturn(
            Map.of(
                "foreign-acc",
                new io.minio.admin.UserInfo(io.minio.admin.Status.ENABLED, "x", null, null)));
    Slot slot = newSlot("slot-foreign-conflict");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("foreign-acc", "f-pass", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");

    verify(adminClient, never()).addCannedPolicy( anyString(), anyString());

    verify( adminClient, never()).addUser(anyString(), any(io.minio.admin.Status.class), anyString(), any(), any());

    verify(adminClient, never()).setPolicy( anyString(), anyBoolean(), anyString());

    verify(adminClient, never()).deleteUser( anyString());

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("slot-foreign-conflict-2"), spec)))
        .as("retry after rejection must re-run check 2 (group row must not remain)")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");
  }

  @Test
  void acquire_requestedCredentialsGroupReuse_skipsForeignUserProbe() throws Exception {
    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    driver.acquire(shell(newSlot("slot-reuse-probe-1"), spec1));

    when(adminClient.listUsers())
        .thenThrow(new io.minio.errors.MinioException("check-2 probe must not run on group reuse"));

    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult r2 = driver.acquire(shell(newSlot("slot-reuse-probe-2"), spec2));

    assertThat(r2.credentials().username()).isEqualTo("g-u");
  }

  @Test
  void acquire_adminFailure_rollsBack() throws Exception {
    org.mockito.Mockito.doThrow(new RuntimeException("admin down"))
        .when(adminClient)
        .addCannedPolicy(anyString(), anyString());
    Slot slot = newSlot("slot-rollback");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

    verify( adminClient, never()).addUser(anyString(), any(io.minio.admin.Status.class), anyString(), any(), any());

    assertThat(groupMembership.events()).isEmpty();
  }

  @Test
  void acquire_hexCollisionAcrossBuckets_rollsForward() throws Exception {

    Bucket window0 = mock(Bucket.class);
    when(window0.name()).thenReturn("kg-01234567-existing");
    Bucket window1 = mock(Bucket.class);
    when(window1.name()).thenReturn("kg-89abcdef-existing");
    when(dataClient.listBuckets()).thenReturn(List.of(window0, window1));

    Slot slot = newSlot("slot-0123456789abcdeffedcba9876543210");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).isEqualTo("kg-fedcba98-main");
  }

  @Test
  void acquire_allFourWindowsCollide_failsFast() throws Exception {

    Bucket w0 = mock(Bucket.class);
    when(w0.name()).thenReturn("kg-01234567-existing");
    Bucket w1 = mock(Bucket.class);
    when(w1.name()).thenReturn("kg-89abcdef-existing");
    when(dataClient.listBuckets()).thenReturn(List.of(w0, w1));

    Slot slot = newSlot("slot-0123456789abcdef0123456789abcdef");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(SystemException.class)

        .hasMessageContaining("all 4 candidate windows");

    assertThat(groupMembership.events()).isEmpty();
  }

  @Test
  void acquire_bucketCreatedThenFailure_rollsBackBucketAndGroup() throws Exception {
    io.minio.messages.Item item = mock(io.minio.messages.Item.class);
    when(item.objectName()).thenReturn("k1");
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class)))
        .thenAnswer(inv -> List.of(new io.minio.Result<>(item)));
    when(dataClient.removeObjects(any(io.minio.RemoveObjectsArgs.class)))
        .thenAnswer(inv -> List.of());
    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(true);

    org.mockito.Mockito.doThrow(new RuntimeException("bucket down"))
        .when(dataClient)
        .makeBucket(org.mockito.ArgumentMatchers.any(io.minio.MakeBucketArgs.class));

    MinioSlotDriver rollbackDriver = newDriver(new InMemoryCredentialGroupMembership());

    Slot slot = newSlot("slot-rollback-bucket");
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> rollbackDriver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    verify( dataClient, org.mockito.Mockito.never()).bucketExists(any(io.minio.BucketExistsArgs.class));

    verify( dataClient, org.mockito.Mockito.never()).removeBucket(any(io.minio.RemoveBucketArgs.class));

    ArgumentCaptor<String> deletedUser = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> removedPolicy = ArgumentCaptor.forClass(String.class);
    verify(adminClient).deleteUser(deletedUser.capture());
    verify(adminClient).removeCannedPolicy(removedPolicy.capture());
    assertThat(deletedUser.getValue()).matches("ku-[0-9a-f]{8}");
    assertThat(removedPolicy.getValue()).matches("kp-[0-9a-f]{8}");
    assertThat(((InMemoryCredentialGroupMembership) shellMembership).events()).isEmpty();
  }

  @Test
  void acquire_reuseGroupFailure_restoresPolicyToOriginalArnUnion() throws Exception {

    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = driver.acquire(shell(newSlot("slot-reuse-1"), spec1));
    Bucket firstBucket = mock(Bucket.class);
    when(firstBucket.name()).thenReturn(out1.resourceName());
    when(dataClient.listBuckets()).thenReturn(List.of(firstBucket));

    org.mockito.Mockito.doThrow(new RuntimeException("policy down"))
        .when(adminClient)
        .addCannedPolicy(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-b", null);
    spec2.setRequestedCredentials(cred);

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("slot-reuse-2"), spec2)))
        .isInstanceOf(InternalErrorException.class);

    ArgumentCaptor<String> policyCaptor = ArgumentCaptor.forClass(String.class);

    verify(adminClient, times(3)).addCannedPolicy(anyString(), policyCaptor.capture());
    String restored = policyCaptor.getAllValues().get(2);
    assertThat(restored)
        .contains("\"arn:aws:s3:::" + out1.resourceName() + "\"")
        .doesNotContain("tenant-b");

    verify(adminClient, never()).deleteUser( anyString());

    assertThat(groupMembership.hasGroup(1L)).isTrue();
  }

  @Test
  void deprovision_recoveryPath_withSlotCredentials_usesPersistedUsername()
      throws io.minio.errors.MinioException {

    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(cred);
    Slot slot = newSlot("slot-recover-cred");

    String bucket = "kg-abcd1234-main";
    Slot recovered =
        new Slot(
            slot.slotId(),
            "minio",
            bucket,
            null,
            null,
            cred,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    when(dataClient.listBuckets()).thenReturn(List.of());

    driver.deprovision(shell(recovered));

    verify(adminClient).deleteUser("g-u");
    verify(adminClient).removeCannedPolicy("kp-abcd1234");
  }

  @Test
  void deprovision_recoveryPath_cannotLocateGroup_failsFast()
      throws io.minio.errors.MinioException {

    Slot recovered =
        new Slot(
            "slot-recover-x",
            "minio",
            "kg-xxzz99ww-main",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    assertThatThrownBy(() -> driver.deprovision(shell(recovered)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("cannot locate credential group");

    verify(adminClient, never()).deleteUser( anyString());

    verify(adminClient, never()).removeCannedPolicy( anyString());

  }

  @Test
  void deprovision_deleteUserFailure_keepsDirtyMappingAndThrows() throws Exception {

    Slot slot = acquiredSlot("slot-dep-admin-fail", "main");
    org.mockito.Mockito.doThrow(new RuntimeException("admin down"))
        .when(adminClient)
        .deleteUser(anyString());

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);

    assertThat(groupMembership.events()).noneMatch(e -> e.startsWith("leave:"));
  }

  @Test
  void deprovision_retryAfterAdminFailure_isIdempotent() throws Exception {

    Slot slot = acquiredSlot("slot-dep-retry", "main");
    org.mockito.Mockito.doThrow(new RuntimeException("admin down"))
        .doNothing()
        .when(adminClient)
        .deleteUser(anyString());
    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);

    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(false);
    driver.deprovision(shell(slot));

    assertThat(groupMembership.events()).isEmpty();
  }

  @Test
  void deprovision_minioNoSuchUserOrPolicy_toleratedAsTargetStateReached() throws Exception {

    Slot slot = acquiredSlot("slot-dep-missing", "main");
    org.mockito.Mockito.doThrow(
            new io.minio.errors.MinioException(
                "Request failed with response: {\"Code\":\"XMinioAdminNoSuchUser\","
                    + "\"Message\":\"The specified user does not exist.\","
                    + "\"Resource\":\"/minio/admin/v3/remove-user\"}"))
        .when(adminClient)
        .deleteUser(anyString());
    org.mockito.Mockito.doThrow(
            new io.minio.errors.MinioException(
                "Request failed with response: {\"Code\":\"XMinioAdminNoSuchPolicy\","
                    + "\"Message\":\"The canned policy does not exist.\","
                    + "\"Resource\":\"/minio/admin/v3/remove-canned-policy\"}"))
        .when(adminClient)
        .removeCannedPolicy(anyString());

    org.assertj.core.api.Assertions.assertThatCode(() -> driver.deprovision(shell(slot)))
        .doesNotThrowAnyException();

    assertThat(groupMembership.events()).isEmpty();
  }

  @Test
  void provision_nullPayload_isNoOp() throws Exception {
    Slot slot = acquiredSlot("slot-prov-null", "main");

    driver.provision(seedReq(slot), null);

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void provision_emptyEntries_isNoOp() throws Exception {
    Slot slot = acquiredSlot("slot-prov-empty", "main");

    driver.provision(seedReq(slot), new MinioSeedPayload(List.of()));

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void provision_nonMinioPayload_throws() throws Exception {
    Slot slot = acquiredSlot("slot-prov-bad", "main");
    SeedPayload nonMinioPayload = mock(SeedPayload.class);

    assertThatThrownBy(() -> driver.provision(seedReq(slot), nonMinioPayload))
        .isInstanceOf(InternalErrorException.class);

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void provision_nonEmptySeed_delegatesAndEmitsDebugLog() throws Exception {
    Slot slot = acquiredSlot("slot-prov-ok", "main");
    MinioSeedPayload payload =
        new MinioSeedPayload(List.of(new MinioSeedSpec.Entry("k1", "v1".getBytes(), null)));

    try (MockedStatic<MinioBucketOps> ops = mockStatic(MinioBucketOps.class)) {
      driver.provision(seedReq(slot), payload);

      ops.verify(
          () ->
              MinioBucketOps.seedBucket(
                  any(MinioClient.class), eq(slot.resourceName()), eq(payload.entries())));
    }
  }

  @Test
  void provision_failure_throwsDirectly_noDriverSideCleanup() throws Exception {
    Slot slot = acquiredSlot("slot-prov-fail", "main");
    SeedRequest unreachable =
        new SeedRequest(
            slot.slotId(),
            slot.resourceName(),
            slot.credentials(),
            new MinioConnection("http", "127.0.0.1", 1),
            INSTANCE_HANDLE);
    MinioSeedPayload payload =
        new MinioSeedPayload(List.of(new MinioSeedSpec.Entry("k1", "v1".getBytes(), null)));

    assertThatThrownBy(() -> driver.provision(unreachable, payload))
        .isInstanceOf(InternalErrorException.class);

    verify(dataClient, never()).removeBucket( any( io.minio.RemoveBucketArgs.class));

    verify(adminClient, never()).deleteUser( anyString());

    verify(adminClient, never()).removeCannedPolicy( anyString());

    assertThat(groupMembership.events()).noneMatch(e -> e.startsWith("leave:"));
  }

  @Test
  void deprovision_lastSlotOfGroup_deletesUserAndPolicy() throws Exception {
    Slot slot = acquiredSlot("slot-dep-last", "main");
    String bucket = slot.resourceName();
    String accessKey = slot.credentials().username();

    driver.deprovision(shell(slot));

    ArgumentCaptor<io.minio.RemoveBucketArgs> bucketCaptor =
        ArgumentCaptor.forClass(io.minio.RemoveBucketArgs.class);
    verify(dataClient).removeBucket(bucketCaptor.capture());
    assertThat(bucketCaptor.getValue().bucket()).isEqualTo(bucket);
    verify(adminClient).deleteUser(eq(accessKey));
    verify(adminClient)
        .removeCannedPolicy(eq("kp-" + bucket.substring("kg-".length(), "kg-".length() + 8)));

    assertThat(groupMembership.events()).isEmpty();
  }

  @Test
  void deprovision_notLastSlot_keepsUserAndRewritesPolicy() throws Exception {
    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = driver.acquire(shell(newSlot("slot-dep-keep-1"), spec1));
    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult out2 = driver.acquire(shell(newSlot("slot-dep-keep-2"), spec2));
    Bucket remaining = mock(Bucket.class);
    when(remaining.name()).thenReturn(out2.resourceName());
    when(dataClient.listBuckets()).thenReturn(List.of(remaining));

    driver.deprovision(shell(withResource(newSlot("slot-dep-keep-1"), out1.resourceName(), cred)));

    ArgumentCaptor<String> policyCaptor = ArgumentCaptor.forClass(String.class);

    verify(adminClient, times(3)).addCannedPolicy(anyString(), policyCaptor.capture());
    String rewritten = policyCaptor.getAllValues().get(2);
    assertThat(rewritten).contains("-tenant-a", "-tenant-a/*").doesNotContain("main");

    verify(adminClient, never()).deleteUser( anyString());

    verify(adminClient, never()).removeCannedPolicy( anyString());

  }

  @Test
  void deprovision_bucketCleanupFails_keepsDirtyMapping() throws Exception {
    Slot slot = acquiredSlot("slot-dep-fail", "main");
    org.mockito.Mockito.doThrow(new RuntimeException("minio down"))
        .when(dataClient)
        .removeBucket(any(io.minio.RemoveBucketArgs.class));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);

    assertThat(groupMembership.events()).noneMatch(e -> e.startsWith("leave:"));

    verify(adminClient, never()).deleteUser( anyString());

  }

  @Test
  void deprovision_groupBucketScanFails_throwsAndKeepsMapping() throws Exception {
    Slot slot = acquiredSlot("slot-dep-scan-fail", "main");
    when(dataClient.listBuckets()).thenThrow(new IllegalStateException("scan failed"));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("scan failed");
    assertThat(groupMembership.events()).noneMatch(e -> e.startsWith("leave:"));
  }

  @Test
  void deprovision_policyRewriteFails_keepsDirtyMapping() throws Exception {
    SlotCredentials cred = new SlotCredentials("g-u", "g-p", null);
    MinioSlotSpec spec1 = new MinioSlotSpec("main", null);
    spec1.setRequestedCredentials(cred);
    AcquireResult out1 = driver.acquire(shell(newSlot("slot-dep-policy-1"), spec1));
    MinioSlotSpec spec2 = new MinioSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(cred);
    AcquireResult out2 = driver.acquire(shell(newSlot("slot-dep-policy-2"), spec2));
    Bucket remaining = mock(Bucket.class);
    when(remaining.name()).thenReturn(out2.resourceName());
    when(dataClient.listBuckets()).thenReturn(List.of(remaining));
    doThrow(new IllegalStateException("policy write failed"))
        .when(adminClient)
        .addCannedPolicy(anyString(), anyString());

    assertThatThrownBy(
            () ->
                driver.deprovision(
                    shell(withResource(newSlot("slot-dep-policy-1"), out1.resourceName(), cred))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("policy write failed");
    assertThat(groupMembership.events()).noneMatch(e -> e.startsWith("leave:"));
  }

  @Test
  void probeHealth_okAndDown() throws io.minio.errors.MinioException {
    Slot slot = acquiredSlot("slot-probe", "main");
    when(dataClient.listBuckets()).thenReturn(List.of());
    assertThat(driver.probeHealth(slot).healthDetail()).isEqualTo("UP");

    when(dataClient.listBuckets()).thenThrow(new RuntimeException("down"));
    assertThat(driver.probeHealth(slot).healthDetail()).isEqualTo("DOWN");
  }

  @Test
  void probeStats_returnsObjectCount() throws io.minio.errors.MinioException {
    Slot slot = acquiredSlot("slot-stats", "main");
    io.minio.messages.Item item = mock(io.minio.messages.Item.class);
    when(item.objectName()).thenReturn("k1");
    io.minio.Result<io.minio.messages.Item> r = new io.minio.Result<>(item);
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenAnswer(inv -> List.of(r));

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(1);
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("minio", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance minio/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeHealth(newSlot("slot-unreg")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("minio", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance minio/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeStats(newSlot("slot-unreg")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeLogs_emptyPage() {
    Slot slot = acquiredSlot("slot-logs", "main");
    ProbeResult.LogsProbe logs = driver.probeLogs(shell(slot), 0, 50, null);
    assertThat(logs.entries()).isEmpty();
    assertThat(logs.total()).isZero();
  }

  @Test
  void probeLogs_slotIdFailure_isRethrown() {
    ShellRequest request = mock(ShellRequest.class);
    when(request.slotId())
        .thenReturn("slot-logs-fail")
        .thenThrow(new IllegalStateException("slot id failed"))
        .thenReturn("slot-logs-fail");

    assertThatThrownBy(() -> driver.probeLogs(request, 0, 50, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("slot id failed");
  }

  @Test
  void probeStats_withoutBoundInstance_failsFast() {
    Slot slot =
        new Slot(
            "slot-no-instance",
            "minio",
            "kg-x",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> driver.probeStats(slot))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void snapshot_withinCap_returnsSnapPrefixedRef() throws Exception {
    Slot slot = acquiredSlot("slot-snap-ok", "main");
    stubBucketObjects(
        slot.resourceName(),
        Map.of(
            "bin/data.bin",
                stubOf(new byte[] {(byte) 0x80, 0x00, 0x7f, 0x1f}, "application/x-custom"),
            "k2", stubOf("hello".getBytes(), "text/plain")));

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("minio-snap-");
  }

  @Test
  void restore_adminStep_ensuresAndEmptiesBucket() throws Exception {
    Slot slot = acquiredSlot("slot-restore-admin", "main");
    stubBucketObjects(slot.resourceName(), Map.of("k1", stubOf("v1".getBytes(), "text/plain")));
    String ref = driver.snapshot(shell(slot));

    io.minio.messages.Item stale = mock(io.minio.messages.Item.class);
    when(stale.objectName()).thenReturn("stale");
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class)))
        .thenAnswer(inv -> List.of(new io.minio.Result<>(stale)));
    when(dataClient.removeObjects(any(io.minio.RemoveObjectsArgs.class)))
        .thenAnswer(inv -> List.of());

    driver.restoreSameNamespace(shell(slot), ref);

    verify(dataClient, never()).makeBucket( any( io.minio.MakeBucketArgs.class));

    ArgumentCaptor<io.minio.RemoveObjectsArgs> cleared =
        ArgumentCaptor.forClass(io.minio.RemoveObjectsArgs.class);
    verify(dataClient).removeObjects(cleared.capture());
    assertThat(cleared.getValue().bucket()).isEqualTo(slot.resourceName());

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void restore_adminStep_failure_throwsRestoreFailed() throws Exception {
    Slot slot = acquiredSlot("slot-restore-adminfail", "main");
    stubBucketObjects(slot.resourceName(), Map.of("k1", stubOf("v1".getBytes(), "text/plain")));
    String ref = driver.snapshot(shell(slot));

    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class)))
        .thenThrow(new RuntimeException("minio unreachable"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_slotStep_failure_throwsRestoreFailed() throws Exception {
    Slot slot = acquiredSlot("slot-restore-slotfail", "main");
    stubBucketObjects(slot.resourceName(), Map.of("k1", stubOf("v1".getBytes(), "text/plain")));
    String ref = driver.snapshot(shell(slot));

    SeedRequest unreachable =
        new SeedRequest(
            slot.slotId(),
            slot.resourceName(),
            slot.credentials(),
            new MinioConnection("http", "127.0.0.1", 1),
            INSTANCE_HANDLE);
    assertThatThrownBy(() -> driver.restoreSameNamespace(unreachable, ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void snapshot_exceedsCap_failsFast_withoutSilentTruncation() throws Exception {

    MinioPluginProperties props = new MinioPluginProperties();
    props.setSnapshotMaxBytes(10);
    driver = newDriver(props);
    Slot slot = acquiredSlot("slot-snap-cap", "main");
    stubBucketObjects(
        slot.resourceName(),
        Map.of(
            "k1", stubOf(new byte[8], "application/octet-stream"),
            "k2", stubOf(new byte[8], "application/octet-stream")));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("10")
        .hasMessageContaining("not silently truncated")
        .hasMessageContaining("snapshot-max-bytes");
  }

  @Test
  void snapshot_bucketNotExists_emptySnapshot_restoreRecreatesBucket() throws Exception {

    Slot slot = acquiredSlot("slot-snap-empty", "main");
    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(false);

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("minio-snap-");

    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenAnswer(inv -> List.of());
    driver.restoreSameNamespace(shell(slot), ref);
    driver.restoreSameNamespace(seedReq(slot), ref);
    ArgumentCaptor<io.minio.MakeBucketArgs> recreated =
        ArgumentCaptor.forClass(io.minio.MakeBucketArgs.class);
    verify(dataClient).makeBucket(recreated.capture());
    assertThat(recreated.getValue().bucket()).isEqualTo(slot.resourceName());

    verify(dataClient, never()).putObject( any( io.minio.PutObjectArgs.class));

  }

  @Test
  void snapshot_capturesUserMetadataAndTags_intoPayload() throws Exception {
    Slot slot = acquiredSlot("slot-snap-meta", "main");
    stubBucketObjects(
        slot.resourceName(),
        Map.of(
            "meta/full.bin",
            new StubObject(
                new byte[] {1},
                "application/x-custom",
                Map.of("owner", "kailash-it", "env", "it"),
                Map.of("team", "qa")),
            "meta/plain.bin",
            stubOf(new byte[] {2}, "text/plain")));

    String ref = driver.snapshot(shell(slot));

    MinioSnapshotCodec.Decoded decoded = MinioSnapshotCodec.decode(snapshotStore.load(ref));
    MinioObjectSnapshot full = decoded.objects().get("meta/full.bin");
    assertThat(full.userMetadata())
        .as(
            "statObject's x-amz-meta-* lands in the payload (prefix stripped, minio-java"
                + " Title-Case shape)")
        .containsExactlyInAnyOrderEntriesOf(Map.of("Owner", "kailash-it", "Env", "it"));
    assertThat(full.tags()).containsExactlyEntriesOf(Map.of("team", "qa"));
    MinioObjectSnapshot plain = decoded.objects().get("meta/plain.bin");
    assertThat(plain.userMetadata())
        .as("object without metadata → null (empty set normalized)")
        .isNull();
    assertThat(plain.tags()).as("object without tags → null (empty set normalized)").isNull();
  }

  @Test
  void snapshot_metadataCountsTowardByteCap() throws Exception {
    MinioPluginProperties props = new MinioPluginProperties();
    props.setSnapshotMaxBytes(10);
    driver = newDriver(props);
    Slot slot = acquiredSlot("slot-snap-metacap", "main");
    stubBucketObjects(
        slot.resourceName(),
        Map.of("k1", new StubObject(new byte[4], "text/plain", Map.of("k", "v".repeat(20)), null)));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not silently truncated")
        .hasMessageContaining("snapshot-max-bytes");
  }

  @Test
  void restoreObject_mapsContentContentTypeMetadataAndTags() throws Exception {
    MinioClient slotClient = mock(MinioClient.class);
    MinioObjectSnapshot snapshot =
        new MinioObjectSnapshot(
            new byte[] {1, 2, 3},
            "application/x-custom",
            Map.of("owner", "kailash-it"),
            Map.of("team", "qa"));

    MinioSnapshotOps snapshotOps = new MinioSnapshotOps(snapshotStore, new MinioPluginProperties());
    snapshotOps.restoreObject(slotClient, "kg-abcd1234-main", "meta/full.bin", snapshot);

    ArgumentCaptor<io.minio.PutObjectArgs> put =
        ArgumentCaptor.forClass(io.minio.PutObjectArgs.class);
    verify(slotClient).putObject(put.capture());
    assertThat(put.getValue().bucket()).isEqualTo("kg-abcd1234-main");
    assertThat(put.getValue().object()).isEqualTo("meta/full.bin");
    assertThat(put.getValue().contentType().toString()).isEqualTo("application/x-custom");
    assertThat(put.getValue().userMetadata().getFirst("x-amz-meta-owner"))
        .as(
            "userMetadata comes back via headers (getFirst lookup is case-insensitive — same"
                + " normalize)")
        .isEqualTo("kailash-it");
    assertThat(put.getValue().stream().readAllBytes()).containsExactly(1, 2, 3);

    ArgumentCaptor<io.minio.SetObjectTagsArgs> tagArgs =
        ArgumentCaptor.forClass(io.minio.SetObjectTagsArgs.class);
    verify(slotClient).setObjectTags(tagArgs.capture());
    assertThat(tagArgs.getValue().object()).isEqualTo("meta/full.bin");
    assertThat(tagArgs.getValue().tags().get()).containsExactlyEntriesOf(Map.of("team", "qa"));
  }

  @Test
  void restoreObject_nullMetadataAndTags_skipsMetadataWrite() throws Exception {
    MinioClient slotClient = mock(MinioClient.class);
    MinioObjectSnapshot legacy = new MinioObjectSnapshot(new byte[] {9}, "text/plain", null, null);

    MinioSnapshotOps snapshotOps = new MinioSnapshotOps(snapshotStore, new MinioPluginProperties());
    snapshotOps.restoreObject(slotClient, "kg-abcd1234-main", "legacy/a.txt", legacy);

    ArgumentCaptor<io.minio.PutObjectArgs> put =
        ArgumentCaptor.forClass(io.minio.PutObjectArgs.class);
    verify(slotClient).putObject(put.capture());
    assertThat(put.getValue().userMetadata())
        .as(
            "no metadata → builder sets no metadata header (minio-java field stays null), zero"
                + " write-back")
        .isNull();

    verify(slotClient, never()).setObjectTags( any( io.minio.SetObjectTagsArgs.class));

  }

  @Test
  void restore_unknownRef_failsFast() throws Exception {
    Slot slot = acquiredSlot("slot-restore-unknown", "main");
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "minio-snap-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(shell(slot), "minio-snap-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {
    InMemorySnapshotStore corruptStore = new InMemorySnapshotStore();
    corruptStore.save("minio-snap-corrupt", new byte[] {1, 2, 3});
    MinioSlotDriver corruptDriver =
        new MinioSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MinioPluginProperties(),
            corruptStore,
            handle -> dataClient,
            handle -> adminClient);
    Slot slot = newSlot("slot-restore-corrupt");

    assertThatThrownBy(() -> corruptDriver.restoreSameNamespace(shell(slot), "minio-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_adminStep_idempotentlyRecreatesBucket() throws Exception {
    Slot slot =
        withResource(
            newSlot("slot-restore-recreate"),
            driver
                .acquire(shell(newSlot("slot-restore-recreate"), new MinioSlotSpec("main", null)))
                .resourceName());
    stubBucketObjects(slot.resourceName(), Map.of("k1", stubOf("v1".getBytes(), "text/plain")));
    String ref = driver.snapshot(shell(slot));

    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(false);
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenAnswer(inv -> List.of());

    driver.restoreSameNamespace(shell(slot), ref);

    ArgumentCaptor<io.minio.MakeBucketArgs> recreated =
        ArgumentCaptor.forClass(io.minio.MakeBucketArgs.class);
    verify(dataClient).makeBucket(recreated.capture());
    assertThat(recreated.getValue().bucket()).isEqualTo(slot.resourceName());
  }

  @Test
  void probeStats_countsObjectsBytesAndBucket() throws Exception {

    Slot slot = acquiredSlot("slot-stats2", "main");
    stubListOnly(slot.resourceName(), new long[] {3, 2048});

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(2);
    assertThat(stats.sizeBytes()).isEqualTo("2.0kb");
    assertThat(stats.extra()).containsEntry("bucket", slot.resourceName());

    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class)))
        .thenThrow(new RuntimeException("minio down"));
    ProbeResult.StatsProbe failed = driver.probeStats(slot);
    assertThat(failed.docCount()).isEqualTo(-1);
    assertThat(failed.sizeBytes()).isEqualTo("unknown");
    assertThat(failed.extra()).isEmpty();
  }

  @Test
  void probeHealth_instanceLevel_listBuckets() throws Exception {

    Slot slot = acquiredSlot("slot-health", "main");
    when(dataClient.bucketExists(any(io.minio.BucketExistsArgs.class))).thenReturn(false);
    when(dataClient.listBuckets()).thenReturn(List.of());
    assertThat(driver.probeHealth(slot).healthDetail()).isEqualTo("UP");

    when(dataClient.listBuckets()).thenThrow(new RuntimeException("unreachable"));
    assertThat(driver.probeHealth(slot).healthDetail()).isEqualTo("DOWN");
  }

  private record StubObject(
      byte[] content,
      String contentType,
      Map<String, String> userMetadata,
      Map<String, String> tags) {}

  private static StubObject stubOf(byte[] content, String contentType) {
    return new StubObject(content, contentType, null, null);
  }

  private void stubBucketObjects(String bucket, Map<String, StubObject> objects) throws Exception {
    java.util.List<io.minio.Result<io.minio.messages.Item>> results = new java.util.ArrayList<>();
    for (Map.Entry<String, StubObject> entry : objects.entrySet()) {
      String key = entry.getKey();
      StubObject obj = entry.getValue();
      io.minio.messages.Item item = mock(io.minio.messages.Item.class);
      when(item.objectName()).thenReturn(key);
      when(item.size()).thenReturn((long) obj.content().length);
      results.add(new io.minio.Result<>(item));
      when(dataClient.statObject(argThat(args -> args != null && key.equals(args.object()))))
          .thenReturn(statResponse(key, obj.contentType(), obj.userMetadata()));
      when(dataClient.getObjectTags(argThat(args -> args != null && key.equals(args.object()))))
          .thenReturn(
              obj.tags() == null
                  ? io.minio.messages.Tags.newObjectTags(Map.of())
                  : io.minio.messages.Tags.newObjectTags(obj.tags()));
      when(dataClient.getObject(argThat(args -> args != null && key.equals(args.object()))))
          .thenReturn(
              new io.minio.GetObjectResponse(
                  okhttp3.Headers.of("Content-Type", obj.contentType()),
                  bucket,
                  null,
                  key,
                  new java.io.ByteArrayInputStream(obj.content())));
    }
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenAnswer(inv -> results);
  }

  private void stubListOnly(String bucket, long[] sizes) {
    java.util.List<io.minio.Result<io.minio.messages.Item>> results = new java.util.ArrayList<>();
    for (int i = 0; i < sizes.length; i++) {
      io.minio.messages.Item item = mock(io.minio.messages.Item.class);
      when(item.objectName()).thenReturn("obj-" + i);
      when(item.size()).thenReturn(sizes[i]);
      results.add(new io.minio.Result<>(item));
    }
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenAnswer(inv -> results);
  }

  private static io.minio.StatObjectResponse statResponse(
      String object, String contentType, Map<String, String> userMetadata) {
    okhttp3.Headers.Builder headers =
        new okhttp3.Headers.Builder()
            .add("Content-Type", contentType)
            .add("Last-Modified", "Thu, 01 Jan 2026 00:00:00 GMT");
    if (userMetadata != null) {
      for (Map.Entry<String, String> entry : userMetadata.entrySet()) {
        headers.add("x-amz-meta-" + entry.getKey(), entry.getValue());
      }
    }
    return new io.minio.StatObjectResponse(
        new io.minio.HeadObjectResponse(headers.build(), "bucket", null, object));
  }

  private Slot newSlot(String id) {
    return new Slot(
        id,
        "minio",
        null,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  private Slot slotWithInstance() {
    return new Slot(
        "slot-probe-cache",
        "minio",
        "kg-x",
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  private Slot acquiredSlot(String id, String suffix) {
    Slot base = newSlot(id);
    AcquireResult out = driver.acquire(shell(base, new MinioSlotSpec(suffix, null)));
    return new Slot(
        base.slotId(),
        base.category(),
        out.resourceName(),
        out.connection(),
        null,
        out.credentials(),
        base.status(),
        null,
        null,
        null,
        null,
        base.instance());
  }

  private Slot withResource(Slot base, String resourceName) {
    return withResource(base, resourceName, base.credentials());
  }

  private Slot withResource(Slot base, String resourceName, SlotCredentials credentials) {
    return new Slot(
        base.slotId(),
        base.category(),
        resourceName,
        base.connection(),
        null,
        credentials,
        base.status(),
        null,
        null,
        null,
        null,
        base.instance());
  }

  private ShellRequest shell(Slot slot, MinioSlotSpec spec) {
    SlotCredentials requested = spec.requestedCredentials();
    if (requested != null && shellMembership instanceof InMemoryCredentialGroupMembership fake) {
      fake.defineGroup(1L, requested.username(), requested.password(), null);
    }
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        MinioSpecTranslator.toShellSpec(spec),
        INSTANCE_HANDLE,
        null,
        null,
        requested == null ? null : 1L);
  }

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE,
        null,
        null,
        sharedUsername(slot.credentials()) ? 1L : null);
  }

  private static boolean sharedUsername(SlotCredentials credentials) {
    return credentials != null && !credentials.username().startsWith("ku-");
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new MinioConnection("http", "ut", 9000),
        INSTANCE_HANDLE);
  }

  @Test
  void sharedReuse_policyUsesInstanceScanUnionNewBucket() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, "slot-scan", "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "shared", "secret", "deadbeef", List.of()));
    Bucket existing = mock(Bucket.class);
    when(existing.name()).thenReturn("kg-deadbeef-existing");
    when(dataClient.listBuckets()).thenReturn(List.of(existing));
    MinioSlotDriver scanDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    AcquireResult result =
        scanDriver.acquire(
            new ShellRequest(
                "slot-scan",
                spec.resourceName("slot-scan"),
                null,
                MinioSpecTranslator.toShellSpec(spec),
                INSTANCE_HANDLE,
                null,
                null,
                42L));

    assertThat(result.resourceName()).isEqualTo("kg-deadbeef-main");
    ArgumentCaptor<String> policy = ArgumentCaptor.forClass(String.class);
    verify(adminClient).addCannedPolicy(eq("kp-deadbeef"), policy.capture());
    assertThat(policy.getValue())
        .contains("kg-deadbeef-existing", "kg-deadbeef-existing/*", "kg-deadbeef-main");
    verify(adminClient, never())
        .addUser(anyString(), any(io.minio.admin.Status.class), anyString(), any(), any());
  }

  @Test
  void deprovision_withoutSlotUsername_failsFastWithoutDerivedFallback() throws Exception {
    ShellRequest req =
        new ShellRequest(
            "slot-no-user",
            "kg-deadbeef-main",
            null,
            new ShellSpec(null, null, null, null, null, null),
            INSTANCE_HANDLE);

    assertThatThrownBy(() -> driver.deprovision(req))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("slotUsername");

    verifyNoInteractions(adminClient);
    verify(dataClient, never()).removeBucket(any(io.minio.RemoveBucketArgs.class));
  }

  @Test
  void sharedReuse_scanFailure_leavesWithoutRewritingPolicy() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, "slot-scan-fail", "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "shared", "secret", "deadbeef", List.of()));
    when(membership.leave(42L, "slot-scan-fail", true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    when(dataClient.listBuckets()).thenThrow(new io.minio.errors.MinioException("scan failed"));
    MinioSlotDriver scanDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                scanDriver.acquire(
                    new ShellRequest(
                        "slot-scan-fail",
                        spec.resourceName("slot-scan-fail"),
                        null,
                        MinioSpecTranslator.toShellSpec(spec),
                        INSTANCE_HANDLE,
                        null,
                        null,
                        42L)))
        .isInstanceOf(InternalErrorException.class);

    verify(membership).leave(42L, "slot-scan-fail", true);
    verify(adminClient, never()).addCannedPolicy(anyString(), anyString());
  }

  @Test
  void sharedInProgress_throwsTransitionalWithoutDriverCalls() throws Exception {
    clearInvocations(dataClient, adminClient);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, "slot-in-progress", "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.IN_PROGRESS, "shared", null, null, List.of()));
    MinioSlotDriver sharedDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        "slot-in-progress",
                        spec.resourceName("slot-in-progress"),
                        null,
                        MinioSpecTranslator.toShellSpec(spec),
                        INSTANCE_HANDLE,
                        null,
                        null,
                        42L)))
        .isInstanceOf(CredentialGroupInProgressException.class)
        .satisfies(
            e ->
                assertThat(((ConflictException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL))
        .hasMessageContaining("42")
        .hasMessageContaining("slot-in-progress");
    verifyNoInteractions(dataClient, adminClient);
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
    verify(membership, never())
        .leave(any(Long.class), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void rollback_bucketCleanupFailure_isLoggedWithoutMaskingOriginalFailure() throws Exception {
    ShellRequest request = shell(newSlot("slot-bucket-cleanup"), new MinioSlotSpec("main", null));
    Object context =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            driver, "contextFor", INSTANCE_HANDLE);
    Object membership =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            driver, "joinGroup", request, context);
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class)))
        .thenThrow(new IllegalStateException("cleanup failed"));

    org.springframework.test.util.ReflectionTestUtils.invokeMethod(
        driver,
        "rollbackAcquire",
        context,
        request,
        membership,
        "kp-test",
        java.util.Set.of(),
        "kg-test",
        true,
        false,
        false,
        new IllegalStateException("original failure"));

    verify(dataClient).listObjects(any(io.minio.ListObjectsArgs.class));
  }

  @Test
  void rollback_missingGroup_treatsAsLastAndCleansSharedAccount() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, "slot-leave-missing", "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    when(membership.leave(42L, "slot-leave-missing", true))
        .thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "group missing"));
    doThrow(new IllegalStateException("original acquire failure"))
        .when(adminClient)
        .setPolicy(anyString(), anyBoolean(), anyString());
    MinioSlotDriver sharedDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        "slot-leave-missing",
                        spec.resourceName("slot-leave-missing"),
                        null,
                        MinioSpecTranslator.toShellSpec(spec),
                        INSTANCE_HANDLE,
                        null,
                        null,
                        42L)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("original acquire failure");
    verify(adminClient).deleteUser("shared");
    verify(adminClient).removeCannedPolicy(anyString());
  }

  @Test
  void rollback_leaveFailure_keepsOriginalExceptionAndSharedAccount() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, "slot-leave-fail", "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    when(membership.leave(42L, "slot-leave-fail", false))
        .thenThrow(new IllegalStateException("leave failed"));
    org.mockito.Mockito.doThrow(new IllegalStateException("original acquire failure"))
        .when(adminClient)
        .addCannedPolicy(anyString(), anyString());
    MinioSlotDriver sharedDriver =
        new MinioSlotDriver(
            catalog,
            membership,
            new MinioPluginProperties(),
            snapshotStore,
            handle -> dataClient,
            handle -> adminClient);
    MinioSlotSpec spec = new MinioSlotSpec("main", null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        "slot-leave-fail",
                        spec.resourceName("slot-leave-fail"),
                        null,
                        MinioSpecTranslator.toShellSpec(spec),
                        INSTANCE_HANDLE,
                        null,
                        null,
                        42L)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(IllegalStateException.class)
        .hasStackTraceContaining("original acquire failure");
    verify(adminClient, never()).deleteUser(anyString());
    verify(adminClient, never()).removeCannedPolicy(anyString());
  }
}
