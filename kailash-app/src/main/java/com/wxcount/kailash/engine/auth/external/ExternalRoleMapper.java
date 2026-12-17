/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import com.wxcount.kailash.sdk.auth.UserRole;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

public final class ExternalRoleMapper {

  private ExternalRoleMapper() {}

  public static UserRole mapRole(
      List<String> roles,
      String subjectId,
      Collection<String> rootRoles,
      Collection<String> agentRoles,
      Collection<String> agentUsers) {
    if (hitsAny(roles, rootRoles)) {
      return UserRole.ROOT;
    }
    if (hitsAny(roles, agentRoles)) {
      return UserRole.AGENT;
    }
    return agentUsers.contains(subjectId) ? UserRole.AGENT : UserRole.USER;
  }

  private static boolean hitsAny(List<String> roles, Collection<String> mappedCodes) {
    return roles != null && roles.stream().filter(Objects::nonNull).anyMatch(mappedCodes::contains);
  }
}
