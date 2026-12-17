/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.facade.UserFacade;
import com.wxcount.kailash.sdk.api.UserApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.ChangeOwnPasswordRequest;
import com.wxcount.kailash.sdk.dto.ChangePasswordRequest;
import com.wxcount.kailash.sdk.dto.CreateUserRequest;
import com.wxcount.kailash.sdk.dto.UpdateOwnProfileRequest;
import com.wxcount.kailash.sdk.dto.UserResponse;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController implements UserApi {

  private final UserFacade userFacade;

  public UserController(UserFacade userFacade) {
    this.userFacade = userFacade;
  }

  @Operation(operationId = "createUser")
  @PostMapping
  public UserResponse createUserEndpoint(@Valid @RequestBody CreateUserRequest request) {
    return create(
        request.username(),
        request.nickName(),
        request.password(),
        parseRole(request.role()),
        request.tenantId(),
        request.agentPool());
  }

  @Operation(operationId = "listUsers")
  @GetMapping
  public List<UserResponse> listUsersEndpoint() {
    return list();
  }

  @Operation(operationId = "deleteUser")
  @DeleteMapping("/{id}")
  public void deleteUserEndpoint(@PathVariable String id) {
    delete(id);
  }

  @Operation(operationId = "changePassword")
  @PatchMapping("/{id}/password")
  public void changePasswordEndpoint(
      @PathVariable String id, @Valid @RequestBody ChangePasswordRequest request) {
    changePassword(id, request.newPassword());
  }

  @Operation(operationId = "changeOwnPassword")
  @PatchMapping("/me/password")
  public void changeOwnPasswordEndpoint(@Valid @RequestBody ChangeOwnPasswordRequest request) {
    changeOwnPassword(request.oldPassword(), request.newPassword());
  }

  @Operation(operationId = "getCurrentUser")
  @GetMapping("/me")
  public UserResponse getCurrentUserEndpoint() {
    return getCurrentUser(AuthContext.get().userId());
  }

  @Operation(operationId = "updateOwnProfile")
  @PatchMapping("/me")
  public UserResponse updateOwnProfileEndpoint(
      @Valid @RequestBody UpdateOwnProfileRequest request) {
    return updateOwnProfile(AuthContext.get().userId(), request.username(), request.nickName());
  }

  @Override
  public UserResponse create(
      String username,
      String nickName,
      String password,
      UserRole role,
      String tenantId,
      String agentPool) {
    return userFacade.create(username, nickName, password, role, tenantId, agentPool);
  }

  @Override
  public List<UserResponse> list() {
    return userFacade.list();
  }

  @Override
  public void delete(String userId) {
    userFacade.delete(userId);
  }

  @Override
  public void changePassword(String userId, String newPassword) {
    userFacade.changePassword(userId, newPassword);
  }

  @Override
  public void changeOwnPassword(String oldPassword, String newPassword) {
    userFacade.changeOwnPassword(oldPassword, newPassword);
  }

  @Override
  public UserResponse getCurrentUser(String userId) {
    return userFacade.getCurrentUser(userId);
  }

  @Override
  public UserResponse updateOwnProfile(String userId, String username, String nickName) {
    return userFacade.updateOwnProfile(userId, username, nickName);
  }

  private static UserRole parseRole(String role) {
    try {
      return UserRole.valueOf(role.trim().toUpperCase(java.util.Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "unknown role: " + role + " (expected ROOT|USER|AGENT)");
    }
  }
}
