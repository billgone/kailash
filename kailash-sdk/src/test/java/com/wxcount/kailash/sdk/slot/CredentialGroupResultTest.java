/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialGroupResultTest {

  @Test
  void membership_exposesTheThreeDriverOperationsWithExactSignatures() throws Exception {
    assertThat(
            CredentialGroupMembership.class
                .getMethod("join", long.class, String.class, String.class)
                .getReturnType())
        .isEqualTo(CredentialGroupJoinResult.class);
    assertThat(
            CredentialGroupMembership.class
                .getMethod("confirm", long.class, String.class, String.class, String.class)
                .getReturnType())
        .isEqualTo(void.class);
    assertThat(
            CredentialGroupMembership.class
                .getMethod("leave", long.class, String.class, boolean.class)
                .getReturnType())
        .isEqualTo(CredentialGroupLeaveResult.class);
    assertThat(CredentialGroupJoinDecision.class.getEnumConstants())
        .extracting(Enum::name)
        .containsExactly("CREATE", "REUSE", "IN_PROGRESS");
  }

  @Test
  void joinResult_copiesAndRejectsNullMemberResourceNames() {
    List<String> names = new ArrayList<>(List.of("bucket-a"));
    CredentialGroupJoinResult result =
        new CredentialGroupJoinResult(
            CredentialGroupJoinDecision.REUSE, "group", "pw", null, names);
    names.add("bucket-b");

    assertThat(result.memberResourceNames()).containsExactly("bucket-a");
    assertThatThrownBy(() -> result.memberResourceNames().add("bucket-c"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatNullPointerException()
        .isThrownBy(
            () ->
                new CredentialGroupJoinResult(
                    CredentialGroupJoinDecision.CREATE, "group", "pw", null, null))
        .withMessageContaining("memberResourceNames");
  }

  @Test
  void joinResult_allowsEmptyListsAndNullableInProgressPassword() {
    CredentialGroupJoinResult create =
        new CredentialGroupJoinResult(
            CredentialGroupJoinDecision.CREATE, "group", "pw", null, List.of());
    CredentialGroupJoinResult inProgress =
        new CredentialGroupJoinResult(
            CredentialGroupJoinDecision.IN_PROGRESS, "group", null, null, List.of());

    assertThat(create.memberResourceNames()).isEmpty();
    assertThat(inProgress.memberResourceNames()).isEmpty();
    assertThat(inProgress.password()).isNull();
    assertThat(inProgress.groupHex()).isNull();
  }

  @Test
  void leaveResult_copiesAndRejectsNullMemberResourceNames() {
    List<String> names = new ArrayList<>(List.of("schema-a"));
    CredentialGroupLeaveResult result = new CredentialGroupLeaveResult(true, names);
    names.clear();

    assertThat(result.last()).isTrue();
    assertThat(result.memberResourceNames()).containsExactly("schema-a");
    assertThatThrownBy(() -> result.memberResourceNames().add("schema-b"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatNullPointerException()
        .isThrownBy(() -> new CredentialGroupLeaveResult(false, null))
        .withMessageContaining("memberResourceNames");
  }

  @Test
  void leaveResult_allowsEmptyMemberList() {
    assertThat(new CredentialGroupLeaveResult(true, List.of()).memberResourceNames()).isEmpty();
  }

  @Test
  void credentialGroupState_isPublicEnumWithExactValues() {
    assertThat(Modifier.isPublic(CredentialGroupState.class.getModifiers())).isTrue();
    assertThat(CredentialGroupState.values())
        .extracting(Enum::name)
        .containsExactly("PENDING", "ACTIVE", "RELEASING");
  }
}
