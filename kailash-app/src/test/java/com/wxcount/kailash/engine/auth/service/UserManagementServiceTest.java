/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.agent.websocket.AgentConnectionRegistry;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.cache.BearerIdentityCache;
import com.wxcount.kailash.engine.auth.cache.InvalidationReason;
import com.wxcount.kailash.engine.auth.external.ExternalRoleMapper;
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
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserManagementServiceTest {

  @Mock UserRepository userRepository;
  @Mock SlotRepository slotRepository;
  @Mock SnapshotRepository snapshotRepository;
  @Mock AuthTokenService authTokenService;
  @Mock BearerIdentityCache bearerIdentityCache;
  @Mock ObjectProvider<RemoteUserDirectory> remoteUserDirectory;
  @Mock TenantRegistryService tenantRegistry;
  @Mock ObjectProvider<AgentConnectionRegistry> agentConnections;
  @Mock AgentConnectionRegistry agentConnectionRegistry;

  private UserManagementService service;

  @BeforeEach
  void constructService() {
    service =
        new UserManagementService(
            userRepository,
            slotRepository,
            snapshotRepository,
            authTokenService,
            bearerIdentityCache,
            remoteUserDirectory,
            tenantRegistry,
            agentConnections);
  }

  private void stubAgentConnections() {
    when(agentConnections.getObject()).thenReturn(agentConnectionRegistry);
  }

  @Test
  void delete_unknownUser_throwsNotFoundWithoutSideEffects() {
    when(userRepository.findById("u9")).thenReturn(Optional.empty());

    NotFoundException ex = assertThrows(NotFoundException.class, () -> service.delete("u9"));
    assertEquals("AUTH-1005", ex.getErrorCode().code());

    verify(authTokenService, never()).revokeAllForUser( anyString(), any());

    verify(userRepository, never()).deleteById( anyString());

  }

  @Test
  void delete_userWithSnapshots_throwsConflictWithoutSideEffects() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    when(slotRepository.countByOwner("u1")).thenReturn(0L);
    when(snapshotRepository.countByOwner("u1")).thenReturn(2L);

    ConflictException ex = assertThrows(ConflictException.class, () -> service.delete("u1"));
    assertEquals("AUTH-1012", ex.getErrorCode().code());

    verify(authTokenService, never()).revokeAllForUser( anyString(), any());

    verify(userRepository, never()).deleteById( anyString());

  }

  @Test
  void delete_userWithoutSnapshots_deletesAndDisconnectsAgent() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    when(slotRepository.countByOwner("u1")).thenReturn(0L);
    when(snapshotRepository.countByOwner("u1")).thenReturn(0L);
    stubAgentConnections();

    UserEntity deleted = service.delete("u1");

    verify(authTokenService).revokeAllForUser("u1", InvalidationReason.USER_DELETED);
    verify(userRepository).deleteById("u1");
    verify(agentConnectionRegistry).disconnect(eq("zhangsan"), eq("user deleted"));

    assertEquals("zhangsan", deleted.getUsername());
  }

  private static UserEntity entity(String id, String username) {
    UserEntity user = new UserEntity();
    user.setId(id);
    user.setUsername(username);
    return user;
  }

  @Test
  void changePassword_unknownUser_throwsNotFoundWithoutSideEffects() {
    when(userRepository.findById("u9")).thenReturn(Optional.empty());

    NotFoundException ex =
        assertThrows(NotFoundException.class, () -> service.changePassword("u9", "newpwd123"));
    assertEquals("AUTH-1005", ex.getErrorCode().code());

    verify(userRepository, never()).save(any());

    verify(authTokenService, never()).revokeAllForUser( anyString(), any());

  }

  @Test
  void changeOwnPassword_unknownUser_throwsNotFound() {
    when(userRepository.findById("u9")).thenReturn(Optional.empty());

    NotFoundException ex =
        assertThrows(
            NotFoundException.class,
            () -> service.changeOwnPassword("u9", "oldpwd123", "newpwd123"));
    assertEquals("AUTH-1005", ex.getErrorCode().code());
  }

  @Test
  void changePassword_success_disconnectsAgentConnection() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    stubAgentConnections();

    service.changePassword("u1", "newpwd12345");

    verify(authTokenService).revokeAllForUser("u1", InvalidationReason.PASSWORD_CHANGED);
    verify(agentConnectionRegistry).disconnect(eq("zhangsan"), eq("password changed by root"));
  }

  @Test
  void changeOwnPassword_success_disconnectsAgentConnection() {
    UserEntity user = entity("u1", "zhangsan");
    user.setPasswordHash(new BCryptPasswordEncoder().encode("oldpwd123"));
    when(userRepository.findById("u1")).thenReturn(Optional.of(user));
    stubAgentConnections();

    service.changeOwnPassword("u1", "oldpwd123", "newpwd12345");

    verify(authTokenService).revokeAllForUser("u1", InvalidationReason.PASSWORD_CHANGED);
    verify(agentConnectionRegistry).disconnect(eq("zhangsan"), eq("password changed by self"));
  }

  @Test
  void changeOwnPassword_wrongOldPassword_noDisconnect() {
    UserEntity user = entity("u1", "zhangsan");
    user.setPasswordHash(new BCryptPasswordEncoder().encode("real-old-pw"));
    when(userRepository.findById("u1")).thenReturn(Optional.of(user));

    assertThrows(
        BadRequestException.class, () -> service.changeOwnPassword("u1", "wrong-old", "newpwd123"));

    verify(agentConnectionRegistry, never()).disconnect( anyString(), anyString());

  }

  @Test
  void updateOwnProfile_success_registersProfileInvalidation() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    when(userRepository.existsByUsername("newname")).thenReturn(false);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.updateOwnProfile("u1", "newname", null);

    verify(userRepository).save(any());
    verify(bearerIdentityCache).invalidateUserAfterCommit("u1", InvalidationReason.PROFILE_UPDATED);
  }

  @Test
  void updateOwnProfile_nickNameOnly_doesNotRegisterInvalidation() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    when(userRepository.existsByNickName("新昵称")).thenReturn(false);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.updateOwnProfile("u1", null, "新昵称");

    verify(userRepository).save(any());

    verify(bearerIdentityCache, never()).invalidateUserAfterCommit( anyString(), any());

  }

  @Test
  void updateOwnProfile_usernameConflict_doesNotRegisterInvalidation() {
    when(userRepository.findById("u1")).thenReturn(Optional.of(entity("u1", "zhangsan")));
    when(userRepository.existsByUsername("taken")).thenReturn(true);

    ConflictException ex =
        assertThrows(ConflictException.class, () -> service.updateOwnProfile("u1", "taken", null));
    assertEquals(AuthErrorCode.USERNAME_TAKEN, ex.getErrorCode());

    verify(userRepository, never()).save(any());
    verify(bearerIdentityCache, never()).invalidateUserAfterCommit( anyString(), any());

  }

  @Test
  void getCurrentUser_unknownUser_throwsNotFound() {
    when(userRepository.findById("u9")).thenReturn(Optional.empty());

    NotFoundException ex =
        assertThrows(NotFoundException.class, () -> service.getCurrentUser("u9"));
    assertEquals("AUTH-1005", ex.getErrorCode().code());
  }

  @Test
  void seedRoot_existingRoot_skips() {
    when(userRepository.existsByUsername("root")).thenReturn(true);

    service.seedRoot("it-root-pwd");

    verify(userRepository, never()).save(any());

  }

  @Test
  void seedRoot_absentRoot_createsRootUser() {
    when(userRepository.existsByUsername("root")).thenReturn(false);

    service.seedRoot("it-root-pwd");

    ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
    verify(userRepository).save(captor.capture());
    UserEntity saved = captor.getValue();
    assertEquals("root", saved.getUsername());
    assertEquals("root", saved.getNickName());
    assertEquals(UserRole.ROOT, saved.getRole());
    assertNotNull(saved.getPasswordHash());
    assertTrue(saved.getPasswordHash().startsWith("$2"), "password must be stored BCrypt-hashed");
    assertNotNull(saved.getCreatedAt());
    assertNotNull(saved.getUpdatedAt());
  }

  @Test
  void create_userWithoutTenant_fallsBackToDefaultTenant() {
    when(userRepository.existsByUsername("u1")).thenReturn(false);
    when(userRepository.existsByNickName("n1")).thenReturn(false);
    when(tenantRegistry.isRegistered("tenant-default")).thenReturn(true);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.create("u1", "n1", "pw-12345678", UserRole.USER, null, "  ");

    ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
    verify(userRepository).save(captor.capture());
    assertEquals(
        "tenant-default",
        captor.getValue().getTenantId(),
        "a USER without a tenant lands in default");
    assertNull(captor.getValue().getAgentPool());
  }

  @Test
  void create_userWithUnregisteredTenant_rejected() {
    when(tenantRegistry.isRegistered("tenant-ghost")).thenReturn(false);

    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("u1", "n1", "pw-12345678", UserRole.USER, "tenant-ghost", null));
    assertEquals("KAILASH-4001", ex.getErrorCode().code());

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_root_callsRootOwnershipBranch() {

    when(userRepository.existsByUsername("r3")).thenReturn(false);
    when(userRepository.existsByNickName("n3")).thenReturn(false);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    assertDoesNotThrow(() -> service.create("r3", "n3", "pw-12345678", UserRole.ROOT, null, null));
    ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
    verify(userRepository).save(saved.capture());

    assertEquals("r3", saved.getValue().getUsername());
    assertEquals("n3", saved.getValue().getNickName());
    assertEquals(UserRole.ROOT, saved.getValue().getRole());
  }

  @Test
  void create_userWithUnknownTenant_rejected() {
    when(tenantRegistry.isRegistered("tenant-ghost3")).thenReturn(false);
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("u3", "n3", "pw-12345678", UserRole.USER, "tenant-ghost3", null));
    assertEquals(
        "KAILASH-4001",
        ex.getErrorCode().code(),
        "USER referencing an unregistered tenant gets 400");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_userWithAgentPool_rejectedMessage() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("u4", "n4", "pw-12345678", UserRole.USER, null, "TENANT"));
    assertEquals("only AGENT accounts can have an agent pool", ex.getMessage());

    verify(userRepository, never()).save(any());

  }

  @Test
  void requireByUsername_unknown_throwsNotFound() {
    when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());
    NotFoundException ex =
        assertThrows(NotFoundException.class, () -> service.requireByUsername("ghost"));
    assertEquals("AUTH-1005", ex.getErrorCode().code());
  }

  @Test
  void create_rootWithAgentPool_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("r2", "n2", "pw-12345678", UserRole.ROOT, null, "TENANT"));
    assertEquals(
        "KAILASH-4001",
        ex.getErrorCode().code(),
        "ROOT is platform-level and cannot carry an agent pool");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_rootWithTenant_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("r1", "n1", "pw-12345678", UserRole.ROOT, "tenant-a", null));
    assertEquals(
        "KAILASH-4001",
        ex.getErrorCode().code(),
        "ROOT is platform-level and cannot belong to a tenant");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_userWithAgentPool_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("u1", "n1", "pw-12345678", UserRole.USER, null, "TENANT"));
    assertEquals("KAILASH-4001", ex.getErrorCode().code(), "agentPool is exclusive to AGENT");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_agentWithoutPool_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("a1", "n1", "pw-12345678", UserRole.AGENT, null, null));
    assertEquals("KAILASH-4001", ex.getErrorCode().code(), "AGENT creation requires an agentPool");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_agentWithUnknownPool_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("a1", "n1", "pw-12345678", UserRole.AGENT, null, "SHARED"));
    assertEquals("KAILASH-4001", ex.getErrorCode().code());

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_tenantAgentWithoutTenant_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> service.create("a1", "n1", "pw-12345678", UserRole.AGENT, null, "TENANT"));
    assertEquals("KAILASH-4001", ex.getErrorCode().code(), "a TENANT agent must carry a tenant");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_providerAgentWithTenant_rejected() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () ->
                service.create("a1", "n1", "pw-12345678", UserRole.AGENT, "tenant-a", "PROVIDER"));
    assertEquals(
        "KAILASH-4001",
        ex.getErrorCode().code(),
        "a PROVIDER agent is platform-shared and carries no tenant");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_tenantAgentWithUnknownTenant_rejected() {
    when(tenantRegistry.isRegistered("tenant-ghost2")).thenReturn(false);
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () ->
                service.create(
                    "a2", "n2", "pw-12345678", UserRole.AGENT, "tenant-ghost2", "TENANT"));
    assertEquals(
        "KAILASH-4001",
        ex.getErrorCode().code(),
        "TENANT agent referencing an unregistered tenant gets 400");

    verify(userRepository, never()).save(any());

  }

  @Test
  void create_tenantAgentWithRegisteredTenant_savedWithPoolAndTenant() {
    when(userRepository.existsByUsername("a1")).thenReturn(false);
    when(userRepository.existsByNickName("n1")).thenReturn(false);
    when(tenantRegistry.isRegistered("tenant-a")).thenReturn(true);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.create("a1", "n1", "pw-12345678", UserRole.AGENT, "tenant-a", "TENANT");

    ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
    verify(userRepository).save(captor.capture());
    assertEquals("TENANT", captor.getValue().getAgentPool());
    assertEquals("tenant-a", captor.getValue().getTenantId());
  }

  @Test
  void create_providerAgentLowercasePool_normalizedToUppercase() {
    when(userRepository.existsByUsername("a1")).thenReturn(false);
    when(userRepository.existsByNickName("n1")).thenReturn(false);
    when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service.create("a1", "n1", "pw-12345678", UserRole.AGENT, null, "provider");

    ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
    verify(userRepository).save(captor.capture());
    assertEquals(
        "PROVIDER",
        captor.getValue().getAgentPool(),
        "pool is case-insensitive and always stored uppercase");
    assertNull(captor.getValue().getTenantId());
  }

  private RemoteUserDirectory directoryWith(DirectorySnapshot snapshot) {
    AuthProperties props = new AuthProperties();
    RemoteUserDirectory stub = mock(RemoteUserDirectory.class);
    when(stub.current()).thenReturn(Optional.of(snapshot));
    when(stub.kailashRoleOf(any(DirectoryUser.class)))
        .thenAnswer(
            invocation -> {
              DirectoryUser user = invocation.getArgument(0);
              return ExternalRoleMapper.mapRole(
                  user.roles(),
                  user.id(),
                  props.getExternal().getRootRoles(),
                  props.getExternal().getAgentRoles(),
                  props.getExternal().getAgentUsers());
            });
    return stub;
  }

  @Test
  void getCurrentUserFromDirectory_mapsCurrentUserWithRole() {
    DirectorySnapshot snapshot =
        new DirectorySnapshot(
            List.of(
                new DirectoryUser("u-1", "zhangsan", "Zhang San", "active", List.of("KB_VIEWER")),
                new DirectoryUser(
                    "u-2", "root-ish", "Root-ish", "active", List.of("KAILASH_ROOT"))));
    RemoteUserDirectory directory = directoryWith(snapshot);
    when(remoteUserDirectory.getIfAvailable()).thenReturn(directory);

    UserResponse current = service.getCurrentUserFromDirectory("u-2");

    assertEquals("u-2", current.id());
    assertEquals("root-ish", current.username());
    assertEquals("Root-ish", current.nickName());
    assertEquals("ROOT", current.role());
    assertNull(current.tenantId());
    assertNull(current.agentPool());
    assertNull(current.createdAt());
    verify(userRepository, never()).findById("u-2");
  }

  @Test
  void getCurrentUserFromDirectory_cacheMiss_forcesRefreshAndReturnsNewUser() {
    RemoteUserDirectory directory = mock(RemoteUserDirectory.class);
    when(directory.current())
        .thenReturn(
            Optional.of(
                new DirectorySnapshot(
                    List.of(
                        new DirectoryUser(
                            "u-1", "zhangsan", "Zhang San", "active", List.of("KB_VIEWER"))))));
    when(directory.currentFresh(any(DirectorySnapshot.class)))
        .thenReturn(
            Optional.of(
                new DirectorySnapshot(
                    List.of(
                        new DirectoryUser(
                            "u-new", "new-user", "New User", "active", List.of("KAILASH_ROOT"))))));
    when(directory.kailashRoleOf(any(DirectoryUser.class))).thenReturn(UserRole.ROOT);
    when(remoteUserDirectory.getIfAvailable()).thenReturn(directory);

    UserResponse current = service.getCurrentUserFromDirectory("u-new");

    assertEquals("u-new", current.id());
    assertEquals("ROOT", current.role());
    verify(directory).currentFresh(any(DirectorySnapshot.class));
  }

  @Test
  void getCurrentUserFromDirectory_cacheMissRefreshUnavailable_throws503() {
    RemoteUserDirectory directory = mock(RemoteUserDirectory.class);
    when(directory.current()).thenReturn(Optional.of(new DirectorySnapshot(List.of())));
    when(directory.currentFresh(any(DirectorySnapshot.class))).thenReturn(Optional.empty());
    when(remoteUserDirectory.getIfAvailable()).thenReturn(directory);

    ServiceUnavailableException ex =
        assertThrows(
            ServiceUnavailableException.class, () -> service.getCurrentUserFromDirectory("u-new"));
    assertEquals("KAILASH-4003", ex.getErrorCode().code());
  }

  @Test
  void getCurrentUserFromDirectory_unknownUser_throws404() {
    RemoteUserDirectory directory = mock(RemoteUserDirectory.class);
    DirectorySnapshot snapshot =
        new DirectorySnapshot(
            List.of(
                new DirectoryUser("u-1", "zhangsan", "Zhang San", "active", List.of("KB_VIEWER"))));
    when(directory.current()).thenReturn(Optional.of(snapshot));
    when(directory.currentFresh(any(DirectorySnapshot.class))).thenReturn(Optional.of(snapshot));
    when(remoteUserDirectory.getIfAvailable()).thenReturn(directory);

    assertThrows(NotFoundException.class, () -> service.getCurrentUserFromDirectory("missing"));
  }

  @Test
  void getCurrentUserFromDirectory_directoryUnavailable_throws503() {
    RemoteUserDirectory unavailable = mock(RemoteUserDirectory.class);
    when(unavailable.current()).thenReturn(Optional.empty());
    when(remoteUserDirectory.getIfAvailable()).thenReturn(unavailable);

    ServiceUnavailableException ex =
        assertThrows(
            ServiceUnavailableException.class, () -> service.getCurrentUserFromDirectory("u-1"));
    assertEquals("KAILASH-4003", ex.getErrorCode().code());
  }

  @Test
  void getCurrentUserFromDirectory_directoryBeanMissing_throwsIllegalState() {
    when(remoteUserDirectory.getIfAvailable()).thenReturn(null);

    assertThrows(InternalErrorException.class, () -> service.getCurrentUserFromDirectory("u-1"));
  }

  @Test
  void listFromDirectory_mapsDirectoryUsers() {
    DirectorySnapshot snapshot =
        new DirectorySnapshot(
            List.of(
                new DirectoryUser("u-1", "zhangsan", "Zhang San", "active", List.of("KB_VIEWER")),
                new DirectoryUser(
                    "u-2", "root-ish", "Root-ish", "inactive", List.of("KAILASH_ROOT"))));

    RemoteUserDirectory directory = directoryWith(snapshot);
    when(remoteUserDirectory.getIfAvailable()).thenReturn(directory);

    List<UserResponse> listed = service.listFromDirectory();

    assertEquals(2, listed.size());
    UserResponse zhangsan = listed.get(0);
    assertEquals("u-1", zhangsan.id());
    assertEquals("zhangsan", zhangsan.username());
    assertEquals("Zhang San", zhangsan.nickName(), "displayName maps to nickName");
    assertEquals("USER", zhangsan.role());
    assertNull(
        zhangsan.createdAt(),
        "the directory endpoint has no createdAt -- the field is null for remote users");
    assertEquals(
        "ROOT",
        listed.get(1).role(),
        "roles containing KAILASH_ROOT -> ROOT (same predicate as the token side)");
    verify(userRepository, never()).findAll();
  }

  @Test
  void listFromDirectory_directoryUnavailable_throws503() {
    RemoteUserDirectory unavailable = mock(RemoteUserDirectory.class);
    when(unavailable.current()).thenReturn(Optional.empty());
    when(remoteUserDirectory.getIfAvailable()).thenReturn(unavailable);

    ServiceUnavailableException ex =
        assertThrows(ServiceUnavailableException.class, () -> service.listFromDirectory());
    assertEquals(
        "KAILASH-4003",
        ex.getErrorCode().code(),
        "directory unavailable = data source failure -> 503 (does not lie with an empty list)");
  }

  @Test
  void listFromDirectory_directoryBeanMissing_throwsIllegalState() {
    when(remoteUserDirectory.getIfAvailable()).thenReturn(null);

    assertThrows(InternalErrorException.class, () -> service.listFromDirectory());
  }
}
