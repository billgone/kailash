/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import io.minio.admin.MinioAdminClient;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinioGroupStateTest {

  @Test
  @DisplayName(
      "userExistsOnInstance returns true when username matches adminAccessKey even if listUsers is empty")
  void userExistsOnInstance_matchesAdminAccessKeyWhenListUsersEmpty() throws Exception {
    MinioAdminClient adminClient = mock(MinioAdminClient.class);
    when(adminClient.listUsers()).thenReturn(Map.of());

    assertThat(MinioGroupState.userExistsOnInstance(adminClient, "tangka", "tangka")).isTrue();
    assertThat(MinioGroupState.userExistsOnInstance(adminClient, "alice", "tangka")).isFalse();
    assertThat(MinioGroupState.userExistsOnInstance(adminClient, "alice", null)).isFalse();
  }
}
