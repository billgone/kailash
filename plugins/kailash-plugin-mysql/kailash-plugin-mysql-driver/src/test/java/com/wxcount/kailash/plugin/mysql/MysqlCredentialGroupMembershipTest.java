/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MysqlCredentialGroupMembershipTest {

  private static final long GROUP_ID = 42L;
  private static final String SLOT_ID = "11111111-1111-1111-1111-111111111111";
  private static final InstanceHandle INSTANCE =
      new InstanceHandle(
          "mysql",
          "mysql",
          "9",
          "jdbc:mysql://db:3306/",
          null,
          new SlotCredentials("admin", "admin", null),
          Map.of());

  private JdbcTemplate jdbc;
  private CredentialGroupMembership membership;
  private MysqlSlotDriver driver;

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    membership = mock(CredentialGroupMembership.class);
    driver =
        new MysqlSlotDriver(
            mock(InstanceCatalog.class),
            membership,
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc);
  }

  @Test
  void derivedGroup_neverCallsMembership() {
    driver.acquire(request(null, null));
    verifyNoInteractions(membership);
  }

  @Test
  void create_sharedGroup_createsUserAndConfirms() {
    join(CredentialGroupJoinDecision.CREATE, "shared", "secret");
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    InOrder order = inOrder(jdbc, membership);
    order.verify(jdbc).execute("CREATE USER 'shared'@'%' IDENTIFIED BY 'secret'");
    order.verify(membership).confirm(GROUP_ID, SLOT_ID, "secret", null);
  }

  @Test
  void reuse_sharedGroup_skipsCreateUser() {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.startsWith("CREATE USER"));
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
  }

  @Test
  void deprovision_sharedGroupPlaceholder_onlyLeavesWithoutAccountCleanup() {
    driver.deprovision(
        request(
            GROUP_ID, new SlotCredentials("shared", "secret", null), "mysql-pending-" + SLOT_ID));

    verify(membership).leave(GROUP_ID, SLOT_ID, false);
    verifyNoMoreInteractions(membership);
    verifyNoInteractions(jdbc);
  }

  @Test
  void deprovision_notLast_keepsSharedUser() {
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    driver.deprovision(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    InOrder order = inOrder(jdbc, membership);
    order.verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-aaaaaaaa-it`");
    order.verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.startsWith("DROP USER"));
  }

  @Test
  void rollbackCreate_beforeUser_leaveFalse() {
    join(CredentialGroupJoinDecision.CREATE, "shared", "secret");
    when(membership.leave(GROUP_ID, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    doThrow(new org.springframework.dao.DataAccessResourceFailureException("fail"))
        .when(jdbc)
        .execute(anyString());
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, false);
  }

  @Test
  void rollbackReuse_leaveTrue_andKeepsUser() {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    doThrow(new org.springframework.dao.DataAccessResourceFailureException("fail"))
        .when(jdbc)
        .execute(anyString());
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.startsWith("DROP USER"));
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
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
    verify(membership, never())
        .leave(any(Long.class), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void rollback_leaveFailure_keepsOriginalExceptionAndSharedUser() {
    join(CredentialGroupJoinDecision.REUSE, "shared", "secret");
    doThrow(
            new org.springframework.dao.DataAccessResourceFailureException(
                "original acquire failure"))
        .when(jdbc)
        .execute(anyString());
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenThrow(new IllegalStateException("leave failed"));

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class)
        .hasStackTraceContaining("original acquire failure");
    verify(jdbc, atLeastOnce()).execute(org.mockito.ArgumentMatchers.startsWith("DROP DATABASE"));
    verify(jdbc, never()).execute(org.mockito.ArgumentMatchers.startsWith("DROP USER"));
  }

  private void join(CredentialGroupJoinDecision decision, String username, String password) {
    when(membership.join(GROUP_ID, SLOT_ID, password))
        .thenReturn(new CredentialGroupJoinResult(decision, username, password, null, List.of()));
  }

  private ShellRequest request(Long groupId, SlotCredentials credentials) {
    return request(groupId, credentials, "kg-aaaaaaaa-it");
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
}
