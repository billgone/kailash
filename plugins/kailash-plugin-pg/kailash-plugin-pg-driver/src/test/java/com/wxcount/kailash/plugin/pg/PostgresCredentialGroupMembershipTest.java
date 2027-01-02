/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PostgresCredentialGroupMembershipTest {

  private static final long GROUP_ID = 42L;
  private static final String SLOT_ID = "11111111-1111-1111-1111-111111111111";
  private static final InstanceHandle INSTANCE =
      new InstanceHandle(
          "pg",
          "postgresql",
          "18",
          "jdbc:postgresql://db:5432/test",
          null,
          new SlotCredentials("admin", "admin", null),
          Map.of());

  private JdbcTemplate jdbc;
  private CredentialGroupMembership membership;
  private PostgresSlotDriver driver;

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    membership = mock(CredentialGroupMembership.class);
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", "pg")).thenReturn(INSTANCE);
    driver =
        new PostgresSlotDriver(
            catalog,
            membership,
            new PgPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            new SimpleMeterRegistry());
  }

  @Test
  void derivedGroup_neverCallsMembership() {
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            inv -> ((ConnectionCallback<?>) inv.getArgument(0)).doInConnection(connection()));
    AcquireResult result = driver.acquire(request(null, null));
    assertThat(result.credentials().username()).startsWith("ku_");
    verifyNoInteractions(membership);
  }

  @Test
  void create_sharedGroup_confirmsAfterRoleCreation() throws Exception {
    join(CredentialGroupJoinDecision.CREATE, "shared", "secret");
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    String ddl = capturedDdl();
    assertThat(ddl).contains("CREATE ROLE \"shared\" LOGIN PASSWORD E'secret'");
    InOrder order = inOrder(jdbc, membership);
    order.verify(jdbc).execute(any(ConnectionCallback.class));
    order.verify(membership).confirm(GROUP_ID, SLOT_ID, "secret", null);
  }

  @Test
  void reuse_sharedGroup_skipsCreateRole() throws Exception {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    assertThat(capturedDdl()).doesNotContain("CREATE ROLE");
    verify(membership, never()).confirm(anyLong(), anyString(), anyString(), any());
  }

  @Test
  void deprovision_sharedGroupPlaceholder_onlyLeavesWithoutAccountCleanup() {
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    driver.deprovision(
        request(GROUP_ID, new SlotCredentials("shared", "secret", null), "pg-pending-" + SLOT_ID));

    verify(membership).leave(GROUP_ID, SLOT_ID, false);
    verifyNoMoreInteractions(membership);
    verifyNoInteractions(jdbc);
  }

  @Test
  void deprovision_deletesSchemaBeforeLeave_andOnlyLastDeletesRole() {
    when(membership.leave(eq(GROUP_ID), eq(SLOT_ID), eq(true)))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other-schema")));
    driver.deprovision(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    InOrder order = inOrder(jdbc, membership);
    order.verify(membership).leave(GROUP_ID, SLOT_ID, true);
    order.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_aaaaaaaa_it\" CASCADE");
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.contains("DROP ROLE"));
  }

  @Test
  void rollbackCreate_andReuse_bothLeaveWithCorrectAccountCreated() throws Exception {
    join(CredentialGroupJoinDecision.CREATE, "shared", "secret");
    when(membership.leave(eq(GROUP_ID), eq(SLOT_ID), anyBoolean()))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("fail"));
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, false);
  }

  @Test
  void rollbackReuse_leaveReportsAccountCreatedTrue() throws Exception {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    when(membership.leave(eq(GROUP_ID), eq(SLOT_ID), eq(true)))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("fail"));
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.contains("DROP ROLE"));
  }

  @Test
  void inProgress_sharedGroup_throwsTransitionalWithoutDriverCalls() {
    join(CredentialGroupJoinDecision.IN_PROGRESS, "shared", "secret");

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(CredentialGroupInProgressException.class)
        .satisfies(
            e ->
                assertThat(((ConflictException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL))
        .hasMessageContaining(String.valueOf(GROUP_ID))
        .hasMessageContaining(SLOT_ID);
    verifyNoInteractions(jdbc);
    verify(membership, never()).confirm(anyLong(), anyString(), anyString(), any());
    verify(membership, never()).leave(anyLong(), anyString(), anyBoolean());
  }

  @Test
  void rollback_leaveFailure_keepsOriginalExceptionAndSharedRole() {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenThrow(
            new org.springframework.dao.DataAccessResourceFailureException(
                "original acquire failure"));
    IllegalStateException leaveFailure = new IllegalStateException("leave failed");
    when(membership.leave(GROUP_ID, SLOT_ID, true)).thenThrow(leaveFailure);

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class)
        .satisfies(e -> assertThat(e.getCause().getSuppressed()).containsExactly(leaveFailure));
    verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.startsWith("DROP SCHEMA"));
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.contains("DROP ROLE"));
  }

  @Test
  void confirmFailure_rollsBackCommittedSchemaAndRole() throws Exception {
    join(CredentialGroupJoinDecision.CREATE, "shared", "secret");
    IllegalStateException confirmFailure = new IllegalStateException("confirm failed");
    doThrow(confirmFailure).when(membership).confirm(GROUP_ID, SLOT_ID, "secret", null);
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            inv -> ((ConnectionCallback<?>) inv.getArgument(0)).doInConnection(connection()));

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isSameAs(confirmFailure);

    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_11111111_it\" CASCADE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"shared\"");
    verify(membership).leave(GROUP_ID, SLOT_ID, true);
  }

  private void join(CredentialGroupJoinDecision decision, String username, String password) {
    when(membership.join(GROUP_ID, SLOT_ID, password))
        .thenReturn(new CredentialGroupJoinResult(decision, username, password, null, List.of()));
  }

  private ShellRequest request(Long groupId, SlotCredentials credentials) {
    return request(groupId, credentials, "kg_aaaaaaaa_it");
  }

  private ShellRequest request(Long groupId, SlotCredentials credentials, String resourceName) {
    return new ShellRequest(
        SLOT_ID,
        resourceName,
        credentials == null ? null : credentials.username(),
        new ShellSpec("it", null, credentials, null, null, null),
        INSTANCE,
        null,
        null,
        groupId);
  }

  private Connection connection() throws Exception {
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    return connection;
  }

  private String capturedDdl() throws Exception {
    ArgumentCaptor<ConnectionCallback> captor = ArgumentCaptor.forClass(ConnectionCallback.class);
    verify(jdbc).execute(captor.capture());
    Connection connection = connection();
    captor.getValue().doInConnection(connection);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(connection.createStatement()).execute(sql.capture());
    return sql.getValue();
  }
}
