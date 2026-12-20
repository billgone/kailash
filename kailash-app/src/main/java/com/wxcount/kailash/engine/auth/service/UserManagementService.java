/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.kailash.engine.agent.websocket.AgentConnectionRegistry;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityCache;
import com.wxcount.kailash.engine.auth.cache.InvalidationReason;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectorySnapshot;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectoryUser;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UserResponse;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
@Service
public class UserManagementService {

  private final UserRepository userRepository;
  private final SlotRepository slotRepository;
  private final SnapshotRepository snapshotRepository;
  private final AuthTokenService authTokenService;
  private final BearerIdentityCache bearerIdentityCache;
  private final ObjectProvider<RemoteUserDirectory> remoteUserDirectory;
  private final TenantRegistryService tenantRegistry;
  private final ObjectProvider<AgentConnectionRegistry> agentConnections;
  private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

  public UserManagementService(
      UserRepository userRepository,
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      AuthTokenService authTokenService,
      BearerIdentityCache bearerIdentityCache,
      ObjectProvider<RemoteUserDirectory> remoteUserDirectory,
      TenantRegistryService tenantRegistry,
      ObjectProvider<AgentConnectionRegistry> agentConnections) {
    this.userRepository = userRepository;
    this.slotRepository = slotRepository;
    this.snapshotRepository = snapshotRepository;
    this.authTokenService = authTokenService;
    this.bearerIdentityCache = bearerIdentityCache;
    this.remoteUserDirectory = remoteUserDirectory;
    this.tenantRegistry = tenantRegistry;
    this.agentConnections = agentConnections;
  }

  private void disconnectAgentConnection(String username, String reason) {
    agentConnections.getObject().disconnect(username, reason);
  }

  public UserEntity create(
      String username,
      String nickName,
      String password,
      UserRole role,
      String tenantId,
      String agentPool) {
    String normalizedTenant = normalizeOptional(tenantId);
    String normalizedPool = normalizeOptional(agentPool);
    if (normalizedPool != null) {

      normalizedPool = normalizedPool.toUpperCase(Locale.ROOT);
    }
    if (role == UserRole.USER && normalizedTenant == null) {

      normalizedTenant = TenantRegistryService.DEFAULT_TENANT_ID;
    }
    validateOwnership(role, normalizedTenant, normalizedPool);
    if (userRepository.existsByUsername(username)) {
      throw new ConflictException(
          AuthErrorCode.USERNAME_TAKEN, "username already taken: " + username);
    }
    if (userRepository.existsByNickName(nickName)) {
      throw new ConflictException(
          AuthErrorCode.NICKNAME_TAKEN, "nickName already taken: " + nickName);
    }
    UserEntity entity = new UserEntity();
    entity.setId(NanoIdGenerator.next());

    entity.setUsername(username);
    entity.setNickName(nickName);
    entity.setPasswordHash(passwordEncoder.encode(password));
    entity.setRole(role);
    entity.setTenantId(normalizedTenant);
    entity.setAgentPool(normalizedPool);
    Instant now = Instant.now();
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    UserEntity saved = userRepository.save(entity);
    log.info(
        "[auth] user created: username={}, nickName={}, role={}, tenantId={}, agentPool={}, userId={}",
        username,
        nickName,
        role,
        saved.getTenantId(),
        saved.getAgentPool(),
        saved.getId());
    return saved;
  }

  private void validateOwnership(UserRole role, String tenantId, String agentPool) {
    switch (role) {
      case ROOT -> validateRootOwnership(tenantId, agentPool);
      case USER -> validateUserOwnership(tenantId, agentPool);
      case AGENT -> validateAgentOwnership(tenantId, agentPool);
    }
  }

  private void validateRootOwnership(String tenantId, String agentPool) {
    if (tenantId != null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "ROOT is platform-level and cannot have a tenant");
    }
    if (agentPool != null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "ROOT account cannot have an agent pool");
    }
  }

  private void validateUserOwnership(String tenantId, String agentPool) {
    if (agentPool != null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "only AGENT accounts can have an agent pool");
    }

    if (!tenantRegistry.isRegistered(tenantId)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "unknown tenantId: " + tenantId + " (not in the tenant registry)");
    }
  }

  private void validateAgentOwnership(String tenantId, String agentPool) {
    if (agentPool == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "AGENT accounts require agentPool TENANT or PROVIDER");
    }
    if (!"TENANT".equals(agentPool) && !"PROVIDER".equals(agentPool)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "unknown agentPool: " + agentPool + " (expected TENANT|PROVIDER)");
    }
    if ("TENANT".equals(agentPool)) {
      if (tenantId == null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "TENANT agent accounts require a tenantId");
      }
      if (!tenantRegistry.isRegistered(tenantId)) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "unknown tenantId: " + tenantId + " (not in the tenant registry)");
      }
    } else if (tenantId != null) {

      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "PROVIDER agent accounts must not have a tenantId");
    }
  }

  public List<UserEntity> list() {
    return userRepository.findAll();
  }

  public List<UserResponse> listFromDirectory() {
    RemoteUserDirectory directory = requireRemoteDirectory("listFromDirectory");
    DirectorySnapshot snapshot =
        directory.current().orElseThrow(() -> directoryUnavailable("GET /api/users"));
    return snapshot.list().stream().map(user -> toDirectoryResponse(directory, user)).toList();
  }

  public UserResponse getCurrentUserFromDirectory(String userId) {
    RemoteUserDirectory directory = requireRemoteDirectory("getCurrentUserFromDirectory");
    DirectorySnapshot snapshot =
        directory.current().orElseThrow(() -> directoryUnavailable("GET /api/users/me"));
    Optional<DirectoryUser> found = findDirectoryUser(snapshot, userId);
    if (found.isEmpty()) {

      snapshot =
          directory
              .currentFresh(snapshot)
              .orElseThrow(() -> directoryUnavailable("GET /api/users/me"));
      found = findDirectoryUser(snapshot, userId);
    }
    return found
        .map(user -> toDirectoryResponse(directory, user))
        .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
  }

  private static Optional<DirectoryUser> findDirectoryUser(
      DirectorySnapshot snapshot, String userId) {
    return snapshot.list().stream().filter(user -> user.id().equals(userId)).findFirst();
  }

  private RemoteUserDirectory requireRemoteDirectory(String operation) {
    RemoteUserDirectory directory = remoteUserDirectory.getIfAvailable();
    if (directory == null) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "RemoteUserDirectory not wired (should be present when kailash.auth.mode=external) - "
              + operation
              + " is only callable in external mode");
    }
    return directory;
  }

  private static ServiceUnavailableException directoryUnavailable(String operation) {
    return new ServiceUnavailableException(
        KailashErrorCode.SERVICE_UNAVAILABLE,
        "wxcount-iam user directory unavailable (data source of " + operation + ")");
  }

  private static UserResponse toDirectoryResponse(
      RemoteUserDirectory directory, DirectoryUser user) {
    return new UserResponse(
        user.id(),
        user.username(),
        user.displayName(),
        directory.kailashRoleOf(user).name(),
        null,
        null,
        null);
  }

  public UserEntity delete(String userId) {
    UserEntity user =
        userRepository
            .findById(userId)
            .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
    if (slotRepository.countByOwner(userId) > 0) {
      throw new ConflictException(
          AuthErrorCode.USER_HAS_ACTIVE_SLOTS,
          "user " + user.getUsername() + " still has active slots");
    }

    if (snapshotRepository.countByOwner(userId) > 0) {
      throw new ConflictException(
          AuthErrorCode.USER_HAS_SNAPSHOTS, "user " + user.getUsername() + " still has snapshots");
    }
    authTokenService.revokeAllForUser(userId, InvalidationReason.USER_DELETED);
    userRepository.deleteById(userId);
    disconnectAgentConnection(user.getUsername(), "user deleted");
    log.info("[auth] user deleted: username={}, userId={}", user.getUsername(), userId);
    return user;
  }

  public void changePassword(String userId, String newPassword) {
    UserEntity user =
        userRepository
            .findById(userId)
            .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
    user.setPasswordHash(passwordEncoder.encode(newPassword));
    user.setUpdatedAt(Instant.now());
    userRepository.save(user);
    authTokenService.revokeAllForUser(userId, InvalidationReason.PASSWORD_CHANGED);
    disconnectAgentConnection(user.getUsername(), "password changed by root");
    log.info("[auth] password changed by root: userId={}", userId);
  }

  public void changeOwnPassword(String userId, String oldPassword, String newPassword) {
    UserEntity user =
        userRepository
            .findById(userId)
            .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
    if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
      throw new BadRequestException(AuthErrorCode.INVALID_OLD_PASSWORD);
    }
    user.setPasswordHash(passwordEncoder.encode(newPassword));
    user.setUpdatedAt(Instant.now());
    userRepository.save(user);
    authTokenService.revokeAllForUser(userId, InvalidationReason.PASSWORD_CHANGED);
    disconnectAgentConnection(user.getUsername(), "password changed by self");
    log.info("[auth] password changed by self: userId={}", userId);
  }

  public UserEntity getCurrentUser(String userId) {
    return userRepository
        .findById(userId)
        .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
  }

  public UserEntity requireByUsername(String username) {
    return userRepository
        .findByUsername(username)
        .orElseThrow(() -> new NotFoundException(AuthErrorCode.USER_NOT_FOUND));
  }

  public Optional<UserEntity> findAccount(String username) {
    return userRepository.findByUsername(username);
  }

  public UserEntity updateOwnProfile(String userId, String username, String nickName) {
    UserEntity user = getCurrentUser(userId);
    String newUsername = normalizeOptional(username);
    String newNickName = normalizeOptional(nickName);
    if (newUsername == null && newNickName == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "at least one of username/nickName is required");
    }
    ensureNoProfileConflict(user, newUsername, newNickName);
    String previousUsername = user.getUsername();
    if (newUsername != null) {
      user.setUsername(newUsername);
    }
    if (newNickName != null) {
      user.setNickName(newNickName);
    }
    user.setUpdatedAt(Instant.now());
    UserEntity saved = userRepository.save(user);

    if (usernameChanged(newUsername, previousUsername)) {
      bearerIdentityCache.invalidateUserAfterCommit(userId, InvalidationReason.PROFILE_UPDATED);
    }
    log.info(
        "[auth] profile updated by self: userId={}, username={}, nickName={}",
        userId,
        saved.getUsername(),
        saved.getNickName());
    return saved;
  }

  private void ensureNoProfileConflict(UserEntity user, String newUsername, String newNickName) {
    if (usernameChanged(newUsername, user.getUsername())
        && userRepository.existsByUsername(newUsername)) {
      throw new ConflictException(
          AuthErrorCode.USERNAME_TAKEN, "username already taken: " + newUsername);
    }
    if (newNickName != null
        && !newNickName.equals(user.getNickName())
        && userRepository.existsByNickName(newNickName)) {
      throw new ConflictException(
          AuthErrorCode.NICKNAME_TAKEN, "nickName already taken: " + newNickName);
    }
  }

  private static boolean usernameChanged(String newUsername, String currentUsername) {
    return newUsername != null && !newUsername.equals(currentUsername);
  }

  public void seedRoot(String rootPassword) {
    if (userRepository.existsByUsername("root")) {
      log.info("[auth] root user exists, skip seeding");
      return;
    }
    UserEntity root = new UserEntity();
    root.setId(NanoIdGenerator.next());

    root.setUsername("root");
    root.setNickName("root");
    root.setPasswordHash(passwordEncoder.encode(rootPassword));
    root.setRole(UserRole.ROOT);
    Instant now = Instant.now();
    root.setCreatedAt(now);
    root.setUpdatedAt(now);
    userRepository.save(root);
    log.info("[auth] root user seeded");
  }

  private static String normalizeOptional(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
