/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.minio.driver.MinioInstanceClients.InstanceContext;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import io.minio.messages.ListAllMyBucketsResult.Bucket;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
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

  @Test
  void groupPrefixInUse_detectsOnlyMatchingPrefix() throws Exception {
    MinioClient client = mock(MinioClient.class);
    Bucket match = mock(Bucket.class);
    when(match.name()).thenReturn("kg-abcdef01-member");
    when(client.listBuckets()).thenReturn(List.of(match));

    assertThat(
            new MinioGroupState()
                .groupPrefixInUse(new InstanceContext(client, null), "kg-abcdef01-any"))
        .isTrue();
  }

  @Test
  void groupPrefixInUse_listFailure_isProvisionFailure() throws Exception {
    MinioClient client = mock(MinioClient.class);
    when(client.listBuckets()).thenThrow(new IllegalStateException("list failed"));

    assertThatThrownBy(
            () ->
                new MinioGroupState()
                    .groupPrefixInUse(new InstanceContext(client, null), "kg-abcdef01-any"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.slot.provision_failed")
        .hasCauseInstanceOf(IllegalStateException.class);
  }

  @Test
  void scanGroupBucketArns_listFailure_isDeprovisionFailure() throws Exception {
    MinioClient client = mock(MinioClient.class);
    when(client.listBuckets()).thenThrow(new IllegalStateException("scan failed"));

    assertThatThrownBy(
            () -> new MinioGroupState().scanGroupBucketArns(client, "kg-abcdef01-member"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.slot.deprovision_failed")
        .hasCauseInstanceOf(IllegalStateException.class);
  }

  @Test
  void removeCannedPolicy_nonMissingFailure_isRethrown() throws Exception {
    MinioAdminClient client = mock(MinioAdminClient.class);
    doThrow(new IllegalStateException("policy delete failed"))
        .when(client)
        .removeCannedPolicy(anyString());

    assertThatThrownBy(() -> new MinioGroupState().removeCannedPolicyIdempotently(client, "policy"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("policy delete failed");
  }

  @Test
  void scanGroupBucketArns_returnsOnlyGroupBuckets() throws Exception {
    MinioClient client = mock(MinioClient.class);
    Bucket member = mock(Bucket.class);
    Bucket outsider = mock(Bucket.class);
    when(member.name()).thenReturn("kg-abcdef01-member");
    when(outsider.name()).thenReturn("kg-other-member");
    when(client.listBuckets()).thenReturn(List.of(member, outsider));

    assertThat(new MinioGroupState().scanGroupBucketArns(client, "kg-abcdef01-member"))
        .isEqualTo(Set.of("arn:aws:s3:::kg-abcdef01-member", "arn:aws:s3:::kg-abcdef01-member/*"));
  }
}
