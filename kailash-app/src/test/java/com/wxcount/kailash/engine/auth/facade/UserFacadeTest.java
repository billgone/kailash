/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.facade;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UserResponse;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserFacadeTest {

  private UserManagementService userManagementService;
  private AuditService auditService;
  private AgentMetricsFacade agentMetricsFacade;
  private UserFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @BeforeEach
  void setUp() {
    userManagementService = mock(UserManagementService.class);
    auditService = mock(AuditService.class);
    agentMetricsFacade = mock(AgentMetricsFacade.class);
    facade =
        new UserFacade(
            userManagementService, mock(AuthProperties.class), auditService, agentMetricsFacade);
    AuthContext.set("1", "root", UserRole.ROOT);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void changeOwnPassword_nullOperatorUsername_auditsEmptyUsername() {
    UserManagementService userManagementService = mock(UserManagementService.class);
    AuditService auditService = mock(AuditService.class);
    UserFacade facade =
        new UserFacade(
            userManagementService, mock(AuthProperties.class), auditService, agentMetricsFacade);

    AuthContext.set("9", null, UserRole.USER);

    facade.changeOwnPassword("old-pw", "new-pw-strong");

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().detailJson())
        .isEqualTo("{\"username\":\"\",\"selfService\":true}");
  }

  private static UserEntity entity() {
    UserEntity e = new UserEntity();
    e.setId("u9");
    e.setUsername("victim");
    e.setNickName("nick");
    e.setRole(UserRole.USER);
    e.setCreatedAt(Instant.parse("2026-09-15T00:00:00Z"));
    return e;
  }

  @Test
  void create_escapesUsernameInAuditDetailJson() {
    when(userManagementService.create(any(), any(), any(), eq(UserRole.USER), any(), any()))
        .thenReturn(entity());

    UserResponse created =
        facade.create("weird\"name\\", "nick", "pw-12345678", UserRole.USER, null, null);

    assertThat(created.username()).isEqualTo("victim");
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().detailJson())
        .isEqualTo(
            "{\"username\":\"weird\\\"name\\\\\",\"role\":\"USER\",\"tenantId\":\"\",\"agentPool\":\"\"}");
  }

  private UserFacade externalFacade() {
    AuthProperties external = new AuthProperties();
    external.setMode("external");
    return new UserFacade(userManagementService, external, auditService, agentMetricsFacade);
  }

  private static void assertModeExternal(Runnable call) {
    assertThatThrownBy(call::run)
        .isInstanceOf(SystemException.class)
        .satisfies(
            e ->
                assertThat(((SystemException) e).getErrorCode())
                    .isEqualTo(AuthErrorCode.MODE_EXTERNAL));
  }

  @Test
  void externalMode_localAccountWriteSurface_rejected501() {
    UserFacade externalFacade = externalFacade();

    assertModeExternal(
        () -> externalFacade.create("u", "n", "pw-12345678", UserRole.USER, null, null));
    assertModeExternal(() -> externalFacade.delete("u9"));
    assertModeExternal(() -> externalFacade.changePassword("u9", "pw-87654321"));
    assertModeExternal(() -> externalFacade.changeOwnPassword("old-pw-1", "new-pw-12345"));
    assertModeExternal(() -> externalFacade.updateOwnProfile("1", "u2", "nick2"));
    org.mockito.Mockito.verifyNoInteractions(userManagementService);
  }

  @Test
  void externalMode_getCurrentUser_delegatesToDirectorySource() {
    UserResponse fromDirectory =
        new UserResponse("sub-1", "zhangsan", "Zhang San", "USER", null, null, null);
    when(userManagementService.getCurrentUserFromDirectory("sub-1")).thenReturn(fromDirectory);

    assertThat(externalFacade().getCurrentUser("sub-1")).isSameAs(fromDirectory);
    org.mockito.Mockito.verify(userManagementService, org.mockito.Mockito.never())
        .getCurrentUser("sub-1");
  }

  @Test
  void externalMode_list_delegatesToDirectorySource() {
    UserResponse fromDirectory =
        new UserResponse("sub-1", "zhangsan", "Zhang San", "USER", null, null, null);
    when(userManagementService.listFromDirectory()).thenReturn(java.util.List.of(fromDirectory));

    java.util.List<UserResponse> listed = externalFacade().list();

    assertThat(listed).containsExactly(fromDirectory);
    org.mockito.Mockito.verify(userManagementService, org.mockito.Mockito.never()).list();
  }

  @Test
  void localMode_zeroBehaviorChange_facadeWritesGoThrough() {

    when(userManagementService.create(any(), any(), any(), eq(UserRole.USER), any(), any()))
        .thenReturn(entity());
    assertThat(facade.create("plain", "nick", "pw-12345678", UserRole.USER, null, null))
        .isNotNull();
  }

  @Test
  void create_nullUsernameAuditsEmptyString() {
    when(userManagementService.create(any(), any(), any(), eq(UserRole.USER), any(), any()))
        .thenReturn(entity());

    facade.create(null, "nick", "pw-12345678", UserRole.USER, null, null);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().detailJson())
        .isEqualTo("{\"username\":\"\",\"role\":\"USER\",\"tenantId\":\"\",\"agentPool\":\"\"}");
  }

  @Test
  void delete_success_forgetsAgentMetricsState() {
    when(userManagementService.delete("u9")).thenReturn(entity());

    facade.delete("u9");

    verify(agentMetricsFacade).forget("victim");
  }

  @Test
  void delete_forgetFailure_propagatesError() {
    when(userManagementService.delete("u9")).thenReturn(entity());
    doThrow(
            new InternalErrorException(
                SystemErrorCode.ILLEGAL_STATE, "pull lock could not be acquired"))
        .when(agentMetricsFacade)
        .forget("victim");

    assertThatThrownBy(() -> facade.delete("u9")).isInstanceOf(InternalErrorException.class);

    verify(auditService, never()).record(any(AuditEventRecord.class));
  }

  @Test
  void changePassword_neverForgetsAgentMetricsState() {
    facade.changePassword("u9", "pw-87654321");

    verify(agentMetricsFacade, never()).forget(anyString());
  }

  @Test
  void externalMode_delete_neverForgetsAgentMetricsState() {
    UserFacade externalFacade = externalFacade();

    assertModeExternal(() -> externalFacade.delete("u9"));

    verify(agentMetricsFacade, never()).forget(anyString());
  }
}
