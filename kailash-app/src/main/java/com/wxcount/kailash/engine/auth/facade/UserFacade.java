/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.facade;

import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.api.UserApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UserResponse;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class UserFacade implements UserApi {

  private final UserManagementService userManagementService;
  private final AuthProperties properties;
  private final AuditService auditService;
  private final AgentMetricsFacade agentMetricsFacade;

  public UserFacade(
      UserManagementService userManagementService,
      AuthProperties properties,
      AuditService auditService,
      AgentMetricsFacade agentMetricsFacade) {
    this.userManagementService = userManagementService;
    this.properties = properties;
    this.auditService = auditService;
    this.agentMetricsFacade = agentMetricsFacade;
  }

  @Override
  @Transactional
  public UserResponse create(
      String username,
      String nickName,
      String password,
      UserRole role,
      String tenantId,
      String agentPool) {
    rejectExternalMode("createUser");
    Authz.requireRoot(AuthContext.get());
    UserResponse created =
        toResponse(
            userManagementService.create(username, nickName, password, role, tenantId, agentPool));
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.USER_CREATE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(createDetailJson(username, role, created.tenantId(), created.agentPool()))
            .build());
    return created;
  }

  @Override
  @Transactional(readOnly = true)
  public List<UserResponse> list() {
    Authz.requireRoot(AuthContext.get());
    if (isExternalMode()) {
      return userManagementService.listFromDirectory();
    }
    return userManagementService.list().stream().map(UserFacade::toResponse).toList();
  }

  @Override
  @Transactional
  public void delete(String userId) {
    rejectExternalMode("deleteUser");
    Authz.requireRoot(AuthContext.get());
    UserEntity deleted = userManagementService.delete(userId);
    agentMetricsFacade.forget(deleted.getUsername());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.USER_DELETE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(deleteDetailJson(userId))
            .build());
  }

  @Override
  @Transactional
  public void changePassword(String userId, String newPassword) {
    rejectExternalMode("changePassword");
    Authz.requireRoot(AuthContext.get());
    userManagementService.changePassword(userId, newPassword);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.USER_PASSWORD_CHANGE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(rootPasswordChangeDetailJson(userId))
            .build());
  }

  @Override
  @Transactional
  public void changeOwnPassword(String oldPassword, String newPassword) {
    rejectExternalMode("changeOwnPassword");
    userManagementService.changeOwnPassword(AuthContext.get().userId(), oldPassword, newPassword);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.USER_PASSWORD_CHANGE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(ownPasswordChangeDetailJson(AuthContext.get().username()))
            .build());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String createDetailJson(
      String username, UserRole role, String tenantId, String agentPool) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("username", Objects.requireNonNullElse(username, ""));
    detail.put("role", role.name());
    detail.put("tenantId", Objects.requireNonNullElse(tenantId, ""));
    detail.put("agentPool", Objects.requireNonNullElse(agentPool, ""));
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private static String deleteDetailJson(String userId) {
    return KailashMetaJson.mapper()
        .writeValueAsString(Map.of("userId", Objects.requireNonNullElse(userId, "")));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String rootPasswordChangeDetailJson(String userId) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("userId", Objects.requireNonNullElse(userId, ""));
    detail.put("selfService", false);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String ownPasswordChangeDetailJson(String username) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("username", Objects.requireNonNullElse(username, ""));
    detail.put("selfService", true);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @Override
  @Transactional(readOnly = true)
  public UserResponse getCurrentUser(String userId) {
    if (isExternalMode()) {
      return userManagementService.getCurrentUserFromDirectory(userId);
    }
    return toResponse(userManagementService.getCurrentUser(userId));
  }

  @Override
  @Transactional
  public UserResponse updateOwnProfile(String userId, String username, String nickName) {
    rejectExternalMode("updateOwnProfile");
    return toResponse(userManagementService.updateOwnProfile(userId, username, nickName));
  }

  @Transactional
  public void seedRootIfAbsent() {
    userManagementService.seedRoot(properties.getRootPassword());
  }

  private boolean isExternalMode() {
    return "external".equals(properties.getMode());
  }

  private void rejectExternalMode(String operation) {
    if (isExternalMode()) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[user-facade] external mode rejected local account operation: operation={}",
            operation);
      }
      throw new SystemException(AuthErrorCode.MODE_EXTERNAL);
    }
  }

  private static UserResponse toResponse(UserEntity entity) {
    return new UserResponse(
        entity.getId(),
        entity.getUsername(),
        entity.getNickName(),
        entity.getRole().name(),
        entity.getTenantId(),
        entity.getAgentPool(),
        entity.getCreatedAt());
  }
}
