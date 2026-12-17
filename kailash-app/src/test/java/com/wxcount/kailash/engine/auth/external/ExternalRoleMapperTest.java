/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import com.wxcount.kailash.sdk.auth.UserRole;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("ExternalRoleMapper: ROOT > AGENT (code / exact subject) > USER truth table")
class ExternalRoleMapperTest {

  private static final List<String> ROOT_ROLES = List.of("IAM_USER_MANAGE");
  private static final List<String> AGENT_ROLES = List.of("KAILASH_AGENT_ROLE_CODE");
  private static final List<String> AGENT_USERS = List.of("u-agent-by-subject");

  private UserRole map(List<String> roles, String subjectId) {
    return ExternalRoleMapper.mapRole(roles, subjectId, ROOT_ROLES, AGENT_ROLES, AGENT_USERS);
  }

  @Test
  @DisplayName("no roles and unlisted subject -> USER")
  void noRoleUnlistedSubject_mapsToUser() {
    assertEquals(UserRole.USER, map(List.of(), "u-ordinary"));
    assertEquals(
        UserRole.USER, map(List.of("IAM_TEAM_VIEW"), "u-ordinary"), "unmapped code is ignored");
  }

  @Test
  @DisplayName("null roles -> USER on both channels (null treated as carrying no code)")
  void nullRoles_mapsBySubjectOnly() {
    assertEquals(UserRole.USER, map(null, "u-ordinary"));
    assertEquals(UserRole.AGENT, map(null, "u-agent-by-subject"));
  }

  @Test
  @DisplayName("root code hit -> ROOT")
  void rootCode_mapsToRoot() {
    assertEquals(UserRole.USER, map(List.of("A"), "u-ordinary"));
    assertEquals(
        UserRole.ROOT, map(List.of("A", "IAM_USER_MANAGE"), "u-ordinary"), "any one hit is enough");
  }

  @Test
  @DisplayName("agent code hit -> AGENT")
  void agentCode_mapsToAgent() {
    assertEquals(UserRole.AGENT, map(List.of("A", "KAILASH_AGENT_ROLE_CODE"), "u-ordinary"));
  }

  @Test
  @DisplayName(
      "exact subject listed in agent-users -> AGENT; partial or prefixed subject does not match")
  void exactSubject_mapsToAgent() {
    assertEquals(UserRole.AGENT, map(List.of(), "u-agent-by-subject"));
    assertEquals(UserRole.USER, map(List.of(), "u-agent-by-subject-2"), "suffix must not match");
    assertEquals(UserRole.USER, map(List.of(), "xu-agent-by-subject"), "prefix must not match");
  }

  @Test
  @DisplayName("ROOT wins over the AGENT code channel, the agent-users channel, and both together")
  void rootTakesPrecedenceOverAgentChannels() {
    assertEquals(
        UserRole.ROOT,
        map(List.of("IAM_USER_MANAGE", "KAILASH_AGENT_ROLE_CODE"), "u-ordinary"),
        "root code beats agent code");
    assertEquals(
        UserRole.ROOT,
        map(List.of("IAM_USER_MANAGE"), "u-agent-by-subject"),
        "root code beats listed subject");
    assertEquals(
        UserRole.ROOT,
        map(List.of("IAM_USER_MANAGE", "KAILASH_AGENT_ROLE_CODE"), "u-agent-by-subject"),
        "root code beats both AGENT channels at once");
  }

  @Test
  @DisplayName("agent code wins when the subject is unlisted (the two AGENT channels are OR-ed)")
  void agentChannelsAreOrEd() {
    assertEquals(UserRole.AGENT, map(List.of("KAILASH_AGENT_ROLE_CODE"), "u-ordinary"));
    assertEquals(UserRole.AGENT, map(List.of("IAM_TEAM_VIEW"), "u-agent-by-subject"));
  }

  @Test
  @DisplayName("null role elements are skipped instead of throwing")
  void nullRoleElements_areSkipped() {
    assertEquals(
        UserRole.ROOT,
        map(Arrays.asList("IAM_TEAM_VIEW", null, "IAM_USER_MANAGE"), "u-ordinary"),
        "a null element between real codes must not break the match");
    assertEquals(UserRole.USER, map(Arrays.asList(null, null), "u-ordinary"));
  }

  @Test
  @DisplayName("empty mapped-code sets never hit; agent-users alone still maps AGENT")
  void emptyMappedSets_neverHit() {
    assertEquals(
        UserRole.USER,
        ExternalRoleMapper.mapRole(
            List.of("KAILASH_ROOT", "KAILASH_AGENT"),
            "u-ordinary",
            List.of(),
            List.of(),
            List.of()),
        "the placeholder defaults carry no meaning by themselves");
    assertEquals(
        UserRole.AGENT,
        ExternalRoleMapper.mapRole(
            List.of("KAILASH_ROOT"), "u-agent-by-subject", List.of(), List.of(), AGENT_USERS),
        "agent-users works without any mapped code");
  }
}
