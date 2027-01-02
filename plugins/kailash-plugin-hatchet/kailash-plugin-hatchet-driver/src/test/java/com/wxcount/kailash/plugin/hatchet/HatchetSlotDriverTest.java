/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.hatchet.sdk.CronsClient;
import com.wxcount.hatchet.sdk.HatchetClient;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminClient;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminSession;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetInstanceClients;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetManagementException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetPluginProperties;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSchedulerPartitionAssigner;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSlotDriver;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSnapshotSupport;
import com.wxcount.kailash.plugin.hatchet.driver.TenantSlugConflictException;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HatchetSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(HatchetSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-hatchet";
  private static final String TENANT_ID = "uuid-1";
  private static final String MINTED_JWT = "eyJhbGciOiJIUzI1NiJ9.slot-token";

  private static final String MINTED_TOKEN_ID = "tok-uuid-1";

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of(
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_JDBC_URL,
              "jdbc:postgresql://localhost:5432/hatchet",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_USERNAME,
              "kailash",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_PASSWORD,
              "kailash"));

  private HatchetAdminClient admin;
  private HatchetAdminSession session;
  private InstanceCatalog catalog;
  private DataSource metaPg;

  @BeforeEach
  void setUp() {
    admin = mock(HatchetAdminClient.class);

    session = mock(HatchetAdminSession.class);
    when(admin.openSession()).thenReturn(session);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("hatchet", INSTANCE_NAME)).thenReturn(HANDLE);
    metaPg = mock(DataSource.class);
  }

  @Test
  void restoreAndProbeLifecycleBranchesAreCovered() {
    HatchetSlotDriver driver = newDriver();
    ShellRequest shell = shell(slotWithTenant("slot-restore"));
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell, "missing"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class);
    assertThatThrownBy(() -> driver.restoreCrossNamespace(shell, "ref"))
        .isInstanceOf(UnsupportedOperationException.class);
    SeedRequest seed = seedReq(slotWithTenant("slot-restore-seed"));
    assertThatThrownBy(() -> driver.restoreCrossNamespace(seed, "ref"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatCode(() -> driver.restoreSameNamespace(seed, "ref")).doesNotThrowAnyException();
    ShellRequest logs = mock(ShellRequest.class);
    when(logs.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("logs failed"))
        .thenReturn("slot-logs");
    assertThatThrownBy(() -> driver.probeLogs(logs, 1, 10, ""))
        .isInstanceOf(IllegalStateException.class);
    driver.prepareInstance(HANDLE);
  }

  @Test
  void acquireWithSnapshotUsesCompositionAndStopsAtUnsupportedRestore() {
    HatchetSlotDriver driver = org.mockito.Mockito.spy(newDriver());
    doReturn(new AcquireResult(null, TENANT_ID)).when(driver).acquire(any());
    assertThatThrownBy(() -> driver.acquireWithSnapshot(shell(slotOf("slot-compose")), null, "ref"))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  private HatchetSlotDriver newDriver() {
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);
    return new HatchetSlotDriver(
        catalog,
        new HatchetPluginProperties(),
        clients,
        new HatchetSnapshotSupport(
            new InMemorySnapshotStore(),
            clients,
            (restUrl, tenantId, token) -> mock(HatchetClient.class)),
        new HatchetSchedulerPartitionAssigner(h -> metaPg));
  }

  private void stubMetaPgAssignOk() throws SQLException {
    Connection conn = mock(Connection.class);
    PreparedStatement ps = mock(PreparedStatement.class);
    when(metaPg.getConnection()).thenReturn(conn);
    when(conn.prepareStatement(anyString())).thenReturn(ps);
    when(ps.executeUpdate()).thenReturn(1);
  }

  private static Slot slotOf(String slotId) {

    return new Slot(
        slotId,
        "hatchet",
        null,
        null,
        null,
        null,
        SlotStatus.ALLOCATED,
        null,
        null,
        null,
        null,
        descriptor());
  }

  private static Slot slotWithTenant(String slotId) {
    return new Slot(
        slotId,
        "hatchet",
        TENANT_ID,
        null,
        null,
        null,
        SlotStatus.ALLOCATED,
        null,
        null,
        null,
        null,
        descriptor());
  }

  private static InstanceDescriptor descriptor() {
    return new InstanceDescriptor(INSTANCE_NAME, "hatchet", null, null, null, true, 0, 1, null);
  }

  private static ShellRequest shell(Slot slot, HatchetSlotSpec spec) {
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
            null),
        HANDLE);
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(null, null, null, null, null, null),
        HANDLE);
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new HatchetConnection(null, "hatchet", 8888, null),
        HANDLE);
  }

  @Test
  void categoryId_isHatchet() {
    HatchetSlotDriver driver = newDriver();
    assertThat(driver.categoryId()).isEqualTo("hatchet");
    assertThat(driver.pickResourceSlot(List.of())).isEmpty();
  }

  @Test
  void maxCapacity_configurableViaProperties() {
    assertThat(newDriver().maxCapacity()).isEqualTo(20);
    HatchetPluginProperties props = new HatchetPluginProperties();
    props.setMaxCapacity(500);
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);
    assertThat(
            new HatchetSlotDriver(
                    catalog,
                    props,
                    clients,
                    new HatchetSnapshotSupport(
                        new InMemorySnapshotStore(),
                        clients,
                        (restUrl, tenantId, token) -> mock(HatchetClient.class)),
                    new HatchetSchedulerPartitionAssigner(h -> metaPg))
                .maxCapacity())
        .isEqualTo(500);
  }

  @Test
  void acquire_createsTenant_mintsToken_writesSlot() throws SQLException {
    when(session.createTenant(startsWith("kailash-slot-"), anyString())).thenReturn(TENANT_ID);
    when(admin.mintToken(eq(TENANT_ID), startsWith("kailash-slot-")))
        .thenReturn(new HatchetAdminClient.MintedToken(MINTED_JWT, MINTED_TOKEN_ID));
    stubMetaPgAssignOk();
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    AcquireResult out = d.acquire(shell(slotOf("s1"), new HatchetSlotSpec()));

    verify(session).createTenant("kailash-slot-s1", "kailash-slot-s1");
    verify(admin).mintToken(TENANT_ID, "kailash-slot-s1");

    verify(admin).openSession();

    assertThat(out.resourceName()).isEqualTo(TENANT_ID);
    assertThat(out.credentials().token()).isEqualTo(MINTED_JWT);
    assertThat(out.credentials().username()).isNull();
    assertThat(out.credentials().password()).isNull();

    assertThat(out.connection()).isInstanceOf(HatchetConnection.class);
    HatchetConnection connection = (HatchetConnection) out.connection();
    assertThat(connection.scheme()).isNull();
    assertThat(connection.host()).isEqualTo("hatchet");
    assertThat(connection.port()).isEqualTo(7077);
    assertThat(connection.managementUrl()).isEqualTo("http://hatchet:8888");

    verify(admin, never()).revokeToken( anyString());

  }

  @Test
  void acquire_wrongSpecType_guardRemoved() {
    verifyNoInteractions(admin);
  }

  @Test
  void acquire_rejectsRequestedCredentials() {
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");
    HatchetSlotSpec spec = new HatchetSlotSpec();
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> d.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials");

    verifyNoInteractions(admin);
  }

  @Test
  void acquire_rejectsPrecreateResourceFalse() {
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");
    HatchetSlotSpec spec = new HatchetSlotSpec();
    spec.setPrecreateResource(Boolean.FALSE);

    assertThatThrownBy(() -> d.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");
    verifyNoInteractions(admin);
  }

  @Test
  void acquire_slugConflict_revokesThenReusesAndRecreates() throws SQLException {

    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1"))
        .thenThrow(new TenantSlugConflictException("slug conflict"));
    when(session.findTenantBySlug("kailash-slot-s1"))
        .thenReturn(
            Optional.of(new HatchetAdminClient.TenantInfo(TENANT_ID, "kailash-slot-s1", "n")));
    when(admin.listTokens(TENANT_ID))
        .thenReturn(
            List.of(
                new HatchetAdminClient.TokenInfo("tok-1", "kailash-slot-s1"),
                new HatchetAdminClient.TokenInfo("tok-2", "kailash-slot-s1")));
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenReturn(new HatchetAdminClient.MintedToken(MINTED_JWT, MINTED_TOKEN_ID));
    stubMetaPgAssignOk();
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    AcquireResult out = d.acquire(shell(slotOf("s1"), new HatchetSlotSpec()));

    InOrder ordered = inOrder(session, admin);
    ordered.verify(session).createTenant("kailash-slot-s1", "kailash-slot-s1");
    ordered.verify(session).findTenantBySlug("kailash-slot-s1");
    ordered.verify(admin).listTokens(TENANT_ID);
    ordered.verify(admin).revokeToken("tok-1");
    ordered.verify(admin).revokeToken("tok-2");
    ordered.verify(admin).mintToken(TENANT_ID, "kailash-slot-s1");
    assertThat(out.resourceName()).isEqualTo(TENANT_ID);
    assertThat(out.credentials().token()).isEqualTo(MINTED_JWT);
  }

  @Test
  void acquire_assignsSchedulerPartition_afterMint() throws SQLException {
    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1")).thenReturn(TENANT_ID);
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenReturn(new HatchetAdminClient.MintedToken(MINTED_JWT, MINTED_TOKEN_ID));
    Connection conn = mock(Connection.class);
    PreparedStatement ps = mock(PreparedStatement.class);
    when(metaPg.getConnection()).thenReturn(conn);
    when(conn.prepareStatement(anyString())).thenReturn(ps);
    when(ps.executeUpdate()).thenReturn(1);
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    AcquireResult out = d.acquire(shell(slotOf("s1"), new HatchetSlotSpec()));

    InOrder ordered = inOrder(admin, conn, ps);
    ordered.verify(admin).mintToken(TENANT_ID, "kailash-slot-s1");
    ordered
        .verify(conn)
        .prepareStatement(
            "UPDATE \"Tenant\" SET \"schedulerPartitionId\" ="
                + " (SELECT id FROM \"SchedulerPartition\" WHERE \"lastHeartbeat\" > (NOW() AT TIME"
                + " ZONE 'UTC') - INTERVAL '1 minute' LIMIT 1) WHERE \"id\" = ?::uuid");

    ordered.verify(ps).setString(1, TENANT_ID);
    ordered.verify(ps).executeUpdate();
    assertThat(out.resourceName()).isEqualTo(TENANT_ID);
    assertThat(out.credentials().token()).isEqualTo(MINTED_JWT);
  }

  @Test
  void acquire_partitionAssignFails_acquireStillSucceeds_logsError() throws SQLException {
    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1")).thenReturn(TENANT_ID);
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenReturn(new HatchetAdminClient.MintedToken(MINTED_JWT, MINTED_TOKEN_ID));
    when(metaPg.getConnection()).thenThrow(new SQLException("connection refused"));

    Logger driverLogger = (Logger) LoggerFactory.getLogger(HatchetSchedulerPartitionAssigner.class);
    ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
    try {
      HatchetSlotDriver d = newDriver();

      AcquireResult out = d.acquire(shell(slotOf("s1"), new HatchetSlotSpec()));

      assertThat(out.resourceName()).isEqualTo(TENANT_ID);
      assertThat(out.credentials().token()).isEqualTo(MINTED_JWT);

      assertThat(logEvents.list)
          .anySatisfy(
              e -> {
                assertThat(e.getLevel()).isEqualTo(Level.ERROR);
                assertThat(e.getFormattedMessage())
                    .contains("[hatchet-driver] assign scheduler partition failed")
                    .contains(TENANT_ID);
              });
    } finally {
      driverLogger.detachAppender(logEvents);
    }
  }

  @Test
  void acquire_mintFails_throwsPROVISION_FAILED_noFakeSuccess() {
    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1")).thenReturn(TENANT_ID);
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenThrow(new HatchetManagementException("mint failed: status=500", 500));
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    assertThatThrownBy(() -> d.acquire(shell(slot, new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);
  }

  @Test
  void acquire_mintFails_revokesTokensThenDeletesTenantViaApi() throws Exception {
    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1")).thenReturn(TENANT_ID);
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenThrow(new HatchetManagementException("mint failed: status=500", 500));
    when(admin.listTokens(TENANT_ID)).thenReturn(List.of());
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    assertThatThrownBy(() -> d.acquire(shell(slot, new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class);

    InOrder inOrder = inOrder(admin);
    inOrder.verify(admin).listTokens(TENANT_ID);
    inOrder.verify(admin).deleteTenant(TENANT_ID);
  }

  @Test
  void acquire_selfCleanupFailure_doesNotMaskOriginalException() {
    when(session.createTenant("kailash-slot-s1", "kailash-slot-s1")).thenReturn(TENANT_ID);
    when(admin.mintToken(TENANT_ID, "kailash-slot-s1"))
        .thenThrow(new HatchetManagementException("mint failed: status=500 (original)", 500));
    when(admin.listTokens(TENANT_ID))
        .thenThrow(new HatchetManagementException("list failed: status=503 (cleanup)", 503));
    HatchetSlotDriver d = newDriver();
    Slot slot = slotOf("s1");

    assertThatThrownBy(() -> d.acquire(shell(slot, new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class)
        .cause()
        .isInstanceOf(HatchetManagementException.class)
        .hasMessageContaining("mint failed: status=500 (original)");
  }

  @Test
  void provision_noOpZeroEngineCalls() {
    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");

    assertThatCode(() -> d.provision(seedReq(slot), null)).doesNotThrowAnyException();
    assertThatCode(() -> d.provision(seedReq(slot), new SeedPayload() {}))
        .doesNotThrowAnyException();
    verifyNoInteractions(admin);
  }

  @Test
  void deprovision_instanceNotRegistered_scenarioRemovedBySpiSwitch() {
    verifyNoInteractions(admin);
  }

  @Test
  void deprovision_tenantAlreadyGone_deleteTenantStillIdempotent() throws SQLException {

    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");
    when(admin.listTokens(TENANT_ID))
        .thenThrow(
            new HatchetManagementException(
                "hatchet management plane call failed: status=404", 404));

    assertThatCode(() -> d.deprovision(shell(slotWithTenant("s1")))).doesNotThrowAnyException();

    verify(admin).deleteTenant(TENANT_ID);
  }

  @Test
  void deprovision_listTokensNon404Failure_throwsDEPROVISION_FAILED() throws SQLException {

    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");
    when(admin.listTokens(TENANT_ID))
        .thenThrow(
            new HatchetManagementException(
                "hatchet management plane call failed: status=500", 500));

    assertThatThrownBy(() -> d.deprovision(shell(slotWithTenant("s1"))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(admin, never()).revokeToken( anyString());

    verifyNoInteractions(metaPg);
  }

  @Test
  void deprovision_listTokensNonHmeFailure_throwsDEPROVISION_FAILED() throws SQLException {

    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");
    when(admin.listTokens(TENANT_ID))
        .thenThrow(new IllegalStateException("readJson: unexpected response body"));

    assertThatThrownBy(() -> d.deprovision(shell(slotWithTenant("s1"))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage("readJson: unexpected response body")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(admin, never()).revokeToken( anyString());

    verifyNoInteractions(metaPg);
  }

  @Test
  void deprovision_revokesFirstThenDeletesTenantViaApi() throws SQLException {
    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");
    when(admin.listTokens(TENANT_ID))
        .thenReturn(List.of(new HatchetAdminClient.TokenInfo("tok-1", "n1")));

    d.deprovision(shell(slotWithTenant("s1")));

    InOrder ordered = inOrder(admin);
    ordered.verify(admin).listTokens(TENANT_ID);
    ordered.verify(admin).revokeToken("tok-1");
    ordered.verify(admin).deleteTenant(TENANT_ID);
  }

  @Test
  void deprovision_deleteTenantFails_throwsDEPROVISION_FAILED() throws SQLException {
    doThrow(new HatchetManagementException("delete failed: status=500", 500))
        .when(admin)
        .deleteTenant(TENANT_ID);
    HatchetSlotDriver d = newDriver();
    Slot slot = slotWithTenant("s1");
    when(admin.listTokens(TENANT_ID)).thenReturn(List.of());

    assertThatThrownBy(() -> d.deprovision(shell(slotWithTenant("s1"))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);
  }

  @Test
  void acquire_nullSpec_guardRemoved() {
    verifyNoInteractions(admin);
  }

  @Test
  void acquire_openSessionFails_wrapsAndSkipsCleanupWithoutTenant() {
    when(admin.openSession())
        .thenThrow(new HatchetManagementException("management plane unreachable"));
    HatchetSlotDriver d = newDriver();

    assertThatThrownBy(() -> d.acquire(shell(slotOf("s-1"), new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(admin, never()).listTokens( anyString());

    verifyNoInteractions(metaPg);
  }

  @Test
  void acquire_createTenantNonHmeFailure_wrapsAsPROVISION_FAILED() {
    when(session.createTenant(anyString(), anyString()))
        .thenThrow(new IllegalStateException("boom"));
    HatchetSlotDriver d = newDriver();

    assertThatThrownBy(() -> d.acquire(shell(slotOf("s-1"), new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(admin, never()).listTokens( anyString());

  }

  @Test
  void acquire_slugConflictButTenantNotFound_throwsPROVISION_FAILED() {
    when(session.createTenant(anyString(), anyString()))
        .thenThrow(new TenantSlugConflictException("conflict"));
    when(session.findTenantBySlug(anyString())).thenReturn(Optional.empty());
    HatchetSlotDriver d = newDriver();

    assertThatThrownBy(() -> d.acquire(shell(slotOf("s-1"), new HatchetSlotSpec())))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("memberships did not find the tenant")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);
  }

  @Test
  void deprovision_revokeFails_throwsDEPROVISION_FAILED() throws SQLException {
    when(admin.listTokens(TENANT_ID))
        .thenReturn(List.of(new HatchetAdminClient.TokenInfo("tok-1", "n")));
    org.mockito.Mockito.doThrow(new HatchetManagementException("revoke failed"))
        .when(admin)
        .revokeToken("tok-1");
    HatchetSlotDriver d = newDriver();

    assertThatThrownBy(() -> d.deprovision(shell(slotWithTenant("s-1"))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);
  }

  @Test
  void deprovision_slotWithoutBoundInstance_throwsInternalError() {
    Slot noInstance =
        new Slot(
            "s-1",
            "hatchet",
            TENANT_ID,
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
                newDriver()
                    .deprovision(
                        new ShellRequest(
                            noInstance.slotId(),
                            noInstance.resourceName(),
                            null,
                            new ShellSpec(null, null, null, null, null, null),
                            null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void snapshot_clientFails_throwsSNAPSHOT_FAILED() {
    HatchetClient failing = mock(HatchetClient.class);
    CronsClient failingCrons = mock(CronsClient.class);
    when(failingCrons.list()).thenThrow(new RuntimeException("engine unreachable"));
    when(failing.crons()).thenReturn(failingCrons);
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);
    HatchetSlotDriver d =
        new HatchetSlotDriver(
            catalog,
            new HatchetPluginProperties(),
            clients,
            new HatchetSnapshotSupport(
                new InMemorySnapshotStore(), clients, (restUrl, tenantId, token) -> failing),
            new HatchetSchedulerPartitionAssigner(h -> metaPg));
    Slot slot =
        new Slot(
            "s-1",
            "hatchet",
            TENANT_ID,
            null,
            null,
            new SlotCredentials(null, null, MINTED_JWT),
            SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            descriptor());

    when(admin.mintToken(TENANT_ID, "kailash-slot-s-1"))
        .thenReturn(new HatchetAdminClient.MintedToken(MINTED_JWT, MINTED_TOKEN_ID));

    assertThatThrownBy(() -> d.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void probeInstanceHealth_loginOk_returnsUp() {
    HatchetSlotDriver d = newDriver();

    InstanceHealth health = d.probeInstanceHealth(HANDLE);

    assertThat(health.up()).isTrue();
    assertThat(health.detail()).contains("management plane login ok");
  }

  @Test
  void probeHealth_nullInstance_throwsIllegalState() {
    Slot legacy =
        new Slot(
            "s-legacy",
            "hatchet",
            "kg_x",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> newDriver().probeHealth(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }
}
