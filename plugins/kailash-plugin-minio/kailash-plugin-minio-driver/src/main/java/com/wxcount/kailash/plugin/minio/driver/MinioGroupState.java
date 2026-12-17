/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.minio.driver.MinioInstanceClients.InstanceContext;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import io.minio.admin.Status;
import io.minio.messages.ListAllMyBucketsResult.Bucket;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class MinioGroupState {

  private final CredentialGroupStore groupStore;

  private final ConcurrentMap<String, CredentialGroupRegistry> groupsByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<String, ConcurrentMap<String, String>> groupHexesByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<String, ConcurrentMap<String, Set<String>>> groupBucketsByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<String, ConcurrentMap<String, String>> slotToGroupByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<String, String> slotToBucket = new ConcurrentHashMap<>();

  private final Object groupLock = new Object();

  MinioGroupState(CredentialGroupStore groupStore) {
    this.groupStore = groupStore;
  }

  Object lock() {
    return groupLock;
  }

  CredentialGroupRegistry groupsFor(InstanceHandle instance) {
    String instanceName = instance.name();
    return groupsByInstance.computeIfAbsent(
        instanceName, k -> new CredentialGroupRegistry(MinioSlotDriver.CATEGORY_ID, k, groupStore));
  }

  ConcurrentMap<String, String> groupHexesFor(String instanceName) {
    return groupHexesByInstance.computeIfAbsent(instanceName, k -> new ConcurrentHashMap<>());
  }

  ConcurrentMap<String, Set<String>> groupBucketsFor(String instanceName) {
    return groupBucketsByInstance.computeIfAbsent(instanceName, k -> new ConcurrentHashMap<>());
  }

  ConcurrentMap<String, String> slotToGroupFor(String instanceName) {
    return slotToGroupByInstance.computeIfAbsent(instanceName, k -> new ConcurrentHashMap<>());
  }

  ConcurrentMap<String, String> slotToBucket() {
    return slotToBucket;
  }

  boolean groupPrefixInUse(InstanceContext ctx, String instanceName, String candidateFullName) {
    String hex = SlotNameDeriver.hexOf(candidateFullName);
    if (groupHexesFor(instanceName).containsValue(hex)) {
      return true;
    }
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

  String deriveGroupHex(InstanceContext ctx, String instanceName, String slotId) {
    return SlotNameDeriver.hexOf(
        SlotNameDeriver.derive(slotId, null, c -> groupPrefixInUse(ctx, instanceName, c)));
  }

  SlotCredentials deriveNewGroupCredentials(
      InstanceContext ctx, String instanceName, String slotId, String[] derivedHex) {
    String hex = deriveGroupHex(ctx, instanceName, slotId);
    derivedHex[0] = hex;
    return new SlotCredentials(
        MinioSlotDriver.USER_PREFIX + hex, UUID.randomUUID().toString().replace("-", ""), null);
  }

  static String groupKey(String tenantId, String accessKey) {
    return (tenantId == null ? "\0" : "t:" + tenantId) + "\0" + accessKey;
  }

  private static String accessKeyOf(String scopedKey) {
    int sep = scopedKey.lastIndexOf('\0');
    return sep < 0 ? scopedKey : scopedKey.substring(sep + 1);
  }

  String resolveReuseGroupHex(
      String instanceName,
      String tenantId,
      String accessKey,
      ConcurrentMap<String, String> groupHexes) {
    String key = groupKey(tenantId, accessKey);
    String hex = groupHexes.get(key);
    if (hex == null) {
      hex = groupStore.findGroupHex(MinioSlotDriver.CATEGORY_ID, instanceName, tenantId, accessKey);
      if (hex != null) {
        groupHexes.put(key, hex);
        log.info(
            "[minio-driver] reused group hex back-filled from store: accessKey={}, tenant={},"
                + " instance={}, hex={}",
            accessKey,
            tenantId,
            instanceName,
            hex);
      }
    }
    if (hex == null) {
      log.warn(
          "[minio-driver] reused credential group {} (tenant={}) on instance {} missing group hex"
              + " in both driver cache and store (legacy group created before hex persistence or"
              + " inconsistent state), failing fast",
          accessKey,
          tenantId,
          instanceName);
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "minio reused credential group "
              + accessKey
              + " on instance "
              + instanceName
              + " is missing group hex (not in driver cache nor credential group store,"
              + " please investigate)");
    }
    return hex;
  }

  Set<String> resolveExistingBuckets(
      InstanceContext ctx,
      String instanceName,
      String tenantId,
      String accessKey,
      String hex,
      ConcurrentMap<String, Set<String>> groupBuckets) {
    String key = groupKey(tenantId, accessKey);
    Set<String> cached = groupBuckets.get(key);
    if (cached != null) {
      return cached;
    }
    Set<String> scanned;
    try {
      scanned = scanGroupBucketNames(ctx.dataClient(), hex);
    } catch (Exception e) {
      log.error(
          "[minio-driver] reused group bucket rescan failed: accessKey={}, instance={}, hex={}",
          accessKey,
          instanceName,
          hex,
          e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
    Set<String> rebuilt = ConcurrentHashMap.newKeySet();
    rebuilt.addAll(scanned);
    groupBuckets.put(key, rebuilt);
    log.info(
        "[minio-driver] reused group buckets rebuilt from instance scan: accessKey={},"
            + " instance={}, buckets={}",
        accessKey,
        instanceName,
        scanned);
    return rebuilt;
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
      String bucket)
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
    ctx.adminClient().addCannedPolicy(policyName, policyJson(bucketArns(existingBuckets, bucket)));
    ctx.adminClient().addUser(accessKey, Status.ENABLED, secretKey, null, null);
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
      justification =
          "minio-java has a wide checked-exception surface; callers wrap uniformly as DEPROVISION_FAILED")
  void deleteUserIdempotently(MinioAdminClient adminClient, String accessKey) throws Exception {
    try {
      adminClient.deleteUser(accessKey);
    } catch (Exception e) {
      if (isAdminEntityMissing(e, "XMinioAdminNoSuchUser")) {
        log.info(
            "[minio-driver] delete user not found (idempotent skip, target state reached): user={}",
            accessKey);
        return;
      }
      throw e;
    }
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "minio-java has a wide checked-exception surface; callers wrap uniformly as DEPROVISION_FAILED")
  void removeCannedPolicyIdempotently(MinioAdminClient adminClient, String policyName)
      throws Exception {
    try {
      adminClient.removeCannedPolicy(policyName);
    } catch (Exception e) {
      if (isAdminEntityMissing(e, "XMinioAdminNoSuchPolicy")) {
        log.info(
            "[minio-driver] remove canned policy not found (idempotent skip, target state reached): policy={}",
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

  String resolveAccessKey(ShellRequest req, String bucket, String instanceName) {
    String accessKey = slotToGroupFor(instanceName).get(req.slotId());
    if (accessKey != null) {
      return accessKey;
    }
    String persisted = req.slotUsername();
    if (persisted != null) {
      slotToGroupFor(instanceName).put(req.slotId(), persisted);
      return persisted;
    }
    String derived = MinioSlotDriver.USER_PREFIX + SlotNameDeriver.hexOf(bucket);

    if (derived.matches(
        MinioSlotDriver.USER_PREFIX + "[0-9a-f]{" + MinioSlotDriver.HEX_LENGTH + "}")) {
      log.warn(
          "[minio-driver] deprovision recovery path has no slot credentials, deriving default-group accessKey from bucket name hex: bucket={}, derived={}",
          bucket,
          derived);
      slotToGroupFor(instanceName).put(req.slotId(), derived);
      return derived;
    }
    throw new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "minio deprovision recovery path cannot locate credential group: slotId="
            + req.slotId()
            + " has no slotToGroup mapping, no slot credentials, and bucket name "
            + bucket
            + " cannot derive a default-group accessKey (a group with consumer-specified credentials requires the slot to carry credentials to be deprovisioned after restart)");
  }

  Map<String, String> debugGroupsByAccessKey() {
    Map<String, String> flat = new ConcurrentHashMap<>();
    groupHexesByInstance
        .values()
        .forEach(map -> map.forEach((scopedKey, hex) -> flat.put(accessKeyOf(scopedKey), hex)));
    return Map.copyOf(flat);
  }

  Map<String, String> debugSlotToBucket() {
    return Map.copyOf(slotToBucket);
  }

  Map<String, String> debugSlotToGroup() {
    Map<String, String> flat = new ConcurrentHashMap<>();
    slotToGroupByInstance.values().forEach(flat::putAll);
    return Map.copyOf(flat);
  }
}
