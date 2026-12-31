/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class RabbitmqCredentialGroupMembershipTest {

  private static final long GROUP_ID = 42L;
  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final InstanceHandle INSTANCE =
      new InstanceHandle(
          "rabbitmq",
          "rabbitmq",
          null,
          "amqp://db:5672",
          "http://db:15672",
          new SlotCredentials("admin", "admin", null),
          Map.of());

  private RabbitmqAdmin admin;
  private CredentialGroupMembership membership;
  private RabbitmqSlotDriver driver;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);
    membership = mock(CredentialGroupMembership.class);
    driver =
        new RabbitmqSlotDriver(
            null,
            membership,
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> admin,
            mock(RabbitmqTopologyApplier.class));
  }

  @Test
  void derivedGroup_neverCallsMembership() {
    driver.acquire(request(null, null));
    verifyNoInteractions(membership);
  }

  @Test
  void create_sharedUser_confirmsAfterCreate() {
    join(CredentialGroupJoinDecision.CREATE);
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    InOrder order = inOrder(admin, membership);
    order.verify(admin).createUser("shared", "secret".toCharArray());
    order.verify(membership).confirm(GROUP_ID, SLOT_ID, "secret", null);
  }

  @Test
  void reuse_skipsCreateUser() {
    join(CredentialGroupJoinDecision.REUSE);
    driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    verify(admin, never()).createUser(anyString(), any(char[].class));
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
  }

  @Test
  void deprovision_sharedGroupPlaceholder_onlyLeavesWithoutAccountCleanup() {
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    driver.deprovision(
        request(
            GROUP_ID,
            new SlotCredentials("shared", "secret", null),
            "rabbitmq-pending-" + SLOT_ID));

    verify(membership).leave(GROUP_ID, SLOT_ID, false);
    verifyNoMoreInteractions(membership);
    verifyNoInteractions(admin);
  }

  @Test
  void deprovision_notLast_keepsSharedUser() {
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    driver.deprovision(request(GROUP_ID, new SlotCredentials("shared", "secret", null)));
    InOrder order = inOrder(admin, membership);
    order.verify(admin).deleteVhostIfExists("kg-aaaabbbb-it");
    order.verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(admin, never()).deleteUserIfExists(anyString());
  }

  @Test
  void rollbackCreate_beforeUser_leaveFalse() {
    join(CredentialGroupJoinDecision.CREATE);
    when(membership.leave(GROUP_ID, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    doThrow(new IllegalStateException("create vhost failed")).when(admin).createVhost(anyString());
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, false);
  }

  @Test
  void rollbackReuse_leaveTrue_andKeepsUser() {
    join(CredentialGroupJoinDecision.REUSE);
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    doThrow(new IllegalStateException("grant failed"))
        .when(admin)
        .grantFullPermissions(anyString(), anyString());
    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class);
    verify(membership).leave(GROUP_ID, SLOT_ID, true);
    verify(admin, never()).deleteUserIfExists(anyString());
  }

  @Test
  void inProgress_sharedGroup_throwsTransitionalWithoutDriverCalls() {
    join(CredentialGroupJoinDecision.IN_PROGRESS);

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(CredentialGroupInProgressException.class)
        .satisfies(
            e ->
                assertThat(((ConflictException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL))
        .hasMessageContaining(String.valueOf(GROUP_ID))
        .hasMessageContaining(SLOT_ID);
    verifyNoInteractions(admin);
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
    verify(membership, never())
        .leave(any(Long.class), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void rollback_leaveFailure_keepsOriginalExceptionAndSharedUser() {
    join(CredentialGroupJoinDecision.REUSE);
    doThrow(new IllegalStateException("original acquire failure"))
        .when(admin)
        .grantFullPermissions(anyString(), anyString());
    when(membership.leave(GROUP_ID, SLOT_ID, true))
        .thenThrow(new IllegalStateException("leave failed"));

    assertThatThrownBy(
            () -> driver.acquire(request(GROUP_ID, new SlotCredentials("shared", "secret", null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(IllegalStateException.class)
        .hasStackTraceContaining("original acquire failure");
    verify(admin).deleteVhostIfExists("kg-aaaabbbb-it");
    verify(admin, never()).deleteUserIfExists(anyString());
  }

  private void join(CredentialGroupJoinDecision decision) {
    when(membership.join(GROUP_ID, SLOT_ID, "secret"))
        .thenReturn(new CredentialGroupJoinResult(decision, "shared", "secret", null, List.of()));
  }

  private ShellRequest request(Long groupId, SlotCredentials credentials) {
    return request(groupId, credentials, "kg-aaaabbbb-it");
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
