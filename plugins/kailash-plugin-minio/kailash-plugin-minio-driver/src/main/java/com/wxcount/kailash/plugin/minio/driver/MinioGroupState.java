/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.minio.driver.MinioInstanceClients.InstanceContext;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import io.minio.admin.Status;
import io.minio.messages.ListAllMyBucketsResult.Bucket;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class MinioGroupState {

  private static final int LOCK_STRIPE_COUNT = 256;

  private static final ReentrantLock[] GROUP_LOCKS = new ReentrantLock[LOCK_STRIPE_COUNT];

  static {
    for (int i = 0; i < GROUP_LOCKS.length; i++) {
      GROUP_LOCKS[i] = new ReentrantLock();
    }
  }

  static ReentrantLock lockFor(InstanceHandle instance) {
    return GROUP_LOCKS[Math.floorMod(instance.name().hashCode(), LOCK_STRIPE_COUNT)];
  }

  boolean groupPrefixInUse(InstanceContext ctx, String candidateFullName) {
    String hex = SlotNameDeriver.hexOf(candidateFullName);
    String prefix = SlotNameDeriver.GROUP_PREFIX + hex + "-";
    try {
      for (Bucket bucket : ctx.dataClient().listBuckets()) {
        if (bucket.name().startsWith(prefix)) {
          return true;
        }
      }
      return false;
    } catch (Exception e) {
      log.error("[minio-driver] groupPrefixInUse listBuckets failed, hex={}", hex, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  String deriveGroupHex(InstanceContext ctx, String slotId) {
    return SlotNameDeriver.hexOf(
        SlotNameDeriver.derive(slotId, null, c -> groupPrefixInUse(ctx, c)));
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  void createNewGroupOnInstance(
      InstanceContext ctx,
      ShellSpec spec,
      String adminAccessKey,
      String accessKey,
      String secretKey,
      String policyName,
      Set<String> existingBuckets,
      String bucket,
      Runnable beforePolicy,
      Runnable accountCreated)
      throws Exception {
    if (spec.requestedCredentials() != null
        && userExistsOnInstance(
            ctx.adminClient(), spec.requestedCredentials().username(), adminAccessKey)) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "requestedCredentials.username already exists on the instance (foreign or"
              + " infrastructure account): "
              + spec.requestedCredentials().username());
    }
    beforePolicy.run();
    ctx.adminClient().addCannedPolicy(policyName, policyJson(bucketArns(existingBuckets, bucket)));
    ctx.adminClient().addUser(accessKey, Status.ENABLED, secretKey, null, null);
    accountCreated.run();
    ctx.adminClient().setPolicy(accessKey, false, policyName);
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification = "minio-java has a wide checked-exception surface; callers wrap uniformly")
  static boolean userExistsOnInstance(
      MinioAdminClient adminClient, String username, String adminAccessKey) throws Exception {
    return (adminAccessKey != null && adminAccessKey.equals(username))
        || adminClient.listUsers().keySet().stream()
            .anyMatch(existing -> existing.equals(username));
  }

  static String policyJson(Set<String> bucketArns) {
    StringBuilder sb =
        new StringBuilder(
            "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Effect\":\"Allow\",\"Action\":[\"s3:*\"],\"Resource\":[");
    boolean first = true;
    for (String arn : bucketArns) {
      if (!first) {
        sb.append(',');
      }
      sb.append('"').append(arn).append('"');
      first = false;
    }
    return sb.append("]}]}").toString();
  }

  static Set<String> bucketArns(Set<String> buckets, String newBucket) {
    Set<String> arns = new LinkedHashSet<>();
    for (String bucket : buckets) {
      arns.add("arn:aws:s3:::" + bucket);
      arns.add("arn:aws:s3:::" + bucket + "/*");
    }
    if (newBucket != null) {
      arns.add("arn:aws:s3:::" + newBucket);
      arns.add("arn:aws:s3:::" + newBucket + "/*");
    }
    return arns;
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification = "minio-java has a wide checked-exception surface; callers wrap uniformly")
  Set<String> scanGroupBucketNames(MinioClient dataClient, String hex) throws Exception {
    String prefix = SlotNameDeriver.GROUP_PREFIX + hex + "-";
    Set<String> names = new LinkedHashSet<>();
    for (Bucket bucket : dataClient.listBuckets()) {
      if (bucket.name().startsWith(prefix)) {
        names.add(bucket.name());
      }
    }
    return names;
  }

  Set<String> scanGroupBucketArns(MinioClient dataClient, String anyBucketOfGroup) {
    String hex = SlotNameDeriver.hexOf(anyBucketOfGroup);
    try {
      return bucketArns(scanGroupBucketNames(dataClient, hex), null);
    } catch (Exception e) {
      log.error("[minio-driver] scanGroupBucketArns failed, hex={}", hex, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
  }

  static Set<String> minusBucketArns(Set<String> arns, String bucket) {
    Set<String> out = new LinkedHashSet<>(arns);
    out.remove("arn:aws:s3:::" + bucket);
    out.remove("arn:aws:s3:::" + bucket + "/*");
    return out;
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification = "minio-java has a wide checked-exception surface; callers wrap uniformly")
  void deleteUserIdempotently(MinioAdminClient adminClient, String accessKey) throws Exception {
    try {
      adminClient.deleteUser(accessKey);
    } catch (Exception e) {
      if (isAdminEntityMissing(e, "XMinioAdminNoSuchUser")) {
        log.info("[minio-driver] delete user not found (idempotent skip): user={}", accessKey);
        return;
      }
      throw e;
    }
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification = "minio-java has a wide checked-exception surface; callers wrap uniformly")
  void removeCannedPolicyIdempotently(MinioAdminClient adminClient, String policyName)
      throws Exception {
    try {
      adminClient.removeCannedPolicy(policyName);
    } catch (Exception e) {
      if (isAdminEntityMissing(e, "XMinioAdminNoSuchPolicy")) {
        log.info(
            "[minio-driver] remove canned policy not found (idempotent skip): policy={}",
            policyName);
        return;
      }
      throw e;
    }
  }

  private static boolean isAdminEntityMissing(Exception e, String code) {
    String message = e.getMessage();
    return message != null && message.contains("\"Code\":\"" + code + "\"");
  }
}
