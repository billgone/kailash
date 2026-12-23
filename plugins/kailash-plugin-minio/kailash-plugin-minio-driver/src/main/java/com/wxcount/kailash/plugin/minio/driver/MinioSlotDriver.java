/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.minio.MinioBucketSuffixValidator;
import com.wxcount.kailash.plugin.minio.MinioConnection;
import com.wxcount.kailash.plugin.minio.MinioSeedPayload;
import com.wxcount.kailash.plugin.minio.MinioSlotSpec;
import com.wxcount.kailash.plugin.minio.driver.MinioInstanceClients.InstanceContext;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.EndpointShapeValidator;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.Result;
import io.minio.admin.MinioAdminClient;
import io.minio.messages.Item;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.CloseResource"})
@Slf4j
public class MinioSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "minio";

  static final String USER_PREFIX = "ku-";

  static final String POLICY_PREFIX = "kp-";

  static final int HEX_LENGTH = 8;

  public static final String SNAPSHOT_REF_PREFIX = "minio-snap-";

  private final InstanceCatalog catalog;

  private final CredentialGroupStore groupStore;

  private final MinioPluginProperties properties;

  private final MinioInstanceClients clients;

  private final MinioGroupState groupState;

  private final MinioSnapshotOps snapshotOps;

  public MinioSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MinioPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        MinioInstanceClients::adminDataClient,
        MinioInstanceClients::adminAdminClient);
  }

  public MinioSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MinioPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, MinioClient> dataClientFactory,
      Function<InstanceHandle, MinioAdminClient> adminClientFactory) {
    this.catalog = catalog;
    this.groupStore = groupStore;
    this.properties = properties;
    this.snapshotOps = new MinioSnapshotOps(snapshotStore, properties);
    this.clients = new MinioInstanceClients(dataClientFactory, adminClientFactory);
    this.groupState = new MinioGroupState(groupStore);
  }

  @Override
  public String categoryId() {
    return CATEGORY_ID;
  }

  @Override
  public int maxCapacity() {
    return properties.getMaxCapacity();
  }

  @Override
  public List<String> supportedVersions() {
    return List.of();
  }

  @Override
  public boolean requiresInstances() {
    return true;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return true;
  }

  @Override
  public void validateInstanceDeclaration(InstanceHandle instance) {
    EndpointShapeValidator.requireBareHttpUrl(instance.endpoint(), CATEGORY_ID, instance.name());
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    try {
      int statusCode = fetchLivenessStatusCode(instance);
      if (statusCode == 200) {
        return InstanceHealth.up("health/live ok");
      }
      return InstanceHealth.down("health/live HTTP " + statusCode);
    } catch (BadRequestException e) {

      throw e;
    } catch (InterruptedException e) {

      Thread.currentThread().interrupt();
      log.warn(
          "[minio-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          "interrupted",
          e);
      return InstanceHealth.down("health/live probe interrupted");
    } catch (Exception e) {
      log.warn(
          "[minio-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("health/live failed: " + e.getMessage());
    }
  }

  private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);

  private static final HttpClient PROBE_HTTP_CLIENT =
      HttpClient.newBuilder()
          .connectTimeout(PROBE_TIMEOUT)
          .followRedirects(HttpClient.Redirect.NORMAL)
          .build();

  private static int fetchLivenessStatusCode(InstanceHandle instance)
      throws java.io.IOException, InterruptedException {
    EndpointShapeValidator.requireBareHttpUrl(instance.endpoint(), CATEGORY_ID, instance.name());
    String url = trimTrailingSlash(instance.endpoint()) + "/minio/health/live";
    URI uri = URI.create(url);
    HttpRequest request = HttpRequest.newBuilder(uri).timeout(PROBE_TIMEOUT).GET().build();
    return PROBE_HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  private static String trimTrailingSlash(String endpoint) {
    return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    InstanceHandle instance = requireShellInstance(req);

    MinioConnection connection = MinioInstanceClients.connectionOf(instance);
    InstanceContext ctx = contextFor(instance);
    String instanceName = instance.name();
    String suffix = spec.suffix();

    synchronized (groupState.lock()) {
      String tenantId = req.tenantId();
      SlotCredentials requested = spec.requestedCredentials();

      String[] derivedHex = new String[1];
      CredentialGroupRegistry.GroupMembership membership =
          ctx.groups()
              .joinGroup(
                  requested,
                  () ->
                      groupState.deriveNewGroupCredentials(
                          ctx, instanceName, req.slotId(), derivedHex),
                  tenantId);
      boolean newGroup = membership.newGroup();
      String accessKey = membership.username();
      String secretKey = membership.password();
      String scopedGroupKey = MinioGroupState.groupKey(tenantId, accessKey);
      ConcurrentMap<String, String> groupHexes = groupState.groupHexesFor(instanceName);
      ConcurrentMap<String, Set<String>> groupBuckets = groupState.groupBucketsFor(instanceName);

      String hex;
      if (newGroup) {
        hex =
            requested == null
                ? derivedHex[0]
                : groupState.deriveGroupHex(ctx, instanceName, req.slotId());
      } else {
        hex = groupState.resolveReuseGroupHex(instanceName, tenantId, accessKey, groupHexes);
      }

      String policyName = POLICY_PREFIX + hex;
      String bucket = SlotNameDeriver.GROUP_PREFIX + hex + "-" + suffix;

      Set<String> existingBuckets =
          newGroup
              ? Set.of()
              : groupState.resolveExistingBuckets(
                  ctx, instanceName, tenantId, accessKey, hex, groupBuckets);

      boolean bucketCreated = false;
      try {
        if (newGroup) {
          String adminAccessKey =
              instance.adminCredentials() == null ? null : instance.adminCredentials().username();
          groupState.createNewGroupOnInstance(
              ctx, spec, adminAccessKey, accessKey, secretKey, policyName, existingBuckets, bucket);
        } else {

          ctx.adminClient()
              .addCannedPolicy(
                  policyName,
                  MinioGroupState.policyJson(MinioGroupState.bucketArns(existingBuckets, bucket)));
        }

        if (Boolean.TRUE.equals(spec.precreateResource())) {
          ctx.dataClient().makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
          bucketCreated = true;
        }
      } catch (BadRequestException e) {

        if (newGroup) {
          ctx.groups().abandonGroup(accessKey, tenantId);
        }
        throw e;
      } catch (Exception e) {
        rollbackAcquire(
            ctx,
            instanceName,
            tenantId,
            accessKey,
            policyName,
            newGroup,
            existingBuckets,
            bucket,
            bucketCreated,
            e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      ctx.groups().confirmJoin(accessKey, tenantId);
      if (newGroup) {

        groupStore.saveGroupHex(CATEGORY_ID, instanceName, tenantId, accessKey, hex);
        groupHexes.put(scopedGroupKey, hex);
        groupBuckets.put(scopedGroupKey, ConcurrentHashMap.newKeySet());
      }

      groupBuckets.computeIfAbsent(scopedGroupKey, k -> ConcurrentHashMap.newKeySet()).add(bucket);
      groupState.slotToBucket().put(req.slotId(), bucket);
      groupState.slotToGroupFor(instanceName).put(req.slotId(), accessKey);
      log.info(
          "[minio-driver] acquire ok: slotId={}, instance={}, group={}, bucket={}",
          req.slotId(),
          instanceName,
          accessKey,
          bucket);

      return new AcquireResult(new SlotCredentials(accessKey, secretKey, null), bucket, connection);
    }
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof MinioSeedPayload minioSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be MinioSeedPayload for minio, got: " + payload.getClass().getName());
    }
    if (minioSeed.entries().isEmpty()) {
      return;
    }

    MinioClient slotClient =
        MinioClient.builder()
            .endpoint(MinioInstanceClients.slotBaseUrl(req))
            .credentials(req.slotCredentials().username(), req.slotCredentials().password())
            .build();
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    try {
      MinioBucketOps.seedBucket(slotClient, bucket, minioSeed.entries());
      log.info(
          "[minio-driver] provision ok: slotId={}, bucket={}, entries={}, identity=slot",
          req.slotId(),
          bucket,
          minioSeed.entries().size());
    } catch (Exception e) {
      log.error("[minio-driver] provision failed: slotId={}, bucket={}", req.slotId(), bucket, e);

      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public void deprovision(ShellRequest req) {
    InstanceHandle instance = requireShellInstance(req);
    InstanceContext ctx = contextFor(instance);
    String instanceName = instance.name();
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    String accessKey = groupState.resolveAccessKey(req, bucket, instanceName);
    try {
      MinioBucketOps.emptyAndRemoveBucket(ctx.dataClient(), bucket);
    } catch (Exception e) {
      log.error("[minio-driver] deprovision failed: slotId={}, bucket={}", req.slotId(), bucket, e);
      log.warn(
          "[minio-driver] deprovision failed to empty bucket, keeping dirty mapping slotId={}→bucket={} for later cleanup",
          req.slotId(),
          bucket);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    synchronized (groupState.lock()) {
      String tenantId = req.tenantId();
      String scopedGroupKey = MinioGroupState.groupKey(tenantId, accessKey);
      ConcurrentMap<String, String> groupHexes = groupState.groupHexesFor(instanceName);
      ConcurrentMap<String, Set<String>> groupBuckets = groupState.groupBucketsFor(instanceName);
      boolean knownGroup = groupHexes.containsKey(scopedGroupKey);
      if (knownGroup) {

        Set<String> finalRemainingArns =
            MinioGroupState.minusBucketArns(
                MinioGroupState.bucketArns(
                    groupBuckets.getOrDefault(scopedGroupKey, Set.of()), null),
                bucket);
        try {
          if (!finalRemainingArns.isEmpty()) {

            ctx.adminClient()
                .addCannedPolicy(
                    POLICY_PREFIX + groupHexes.get(scopedGroupKey),
                    MinioGroupState.policyJson(finalRemainingArns));
          }
        } catch (Exception adminFailure) {

          logDeprovisionDirty(req, bucket, adminFailure);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, adminFailure);
        }
        boolean groupEmpty;
        try {

          groupEmpty = ctx.groups().leaveGroup(accessKey, tenantId);
        } catch (SystemException groupMissing) {
          log.info(
              "[minio-driver] deprovision retry recovery: group {} not in registry (already zeroed and removed last time, cleanup failure left dirty mapping), idempotent re-delete",
              accessKey);
          groupEmpty = true;
        }
        if (groupEmpty) {
          try {
            groupState.deleteUserIdempotently(ctx.adminClient(), accessKey);
            groupState.removeCannedPolicyIdempotently(
                ctx.adminClient(), POLICY_PREFIX + groupHexes.get(scopedGroupKey));
          } catch (Exception adminFailure) {
            logDeprovisionDirty(req, bucket, adminFailure);
            throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, adminFailure);
          }
          groupHexes.remove(scopedGroupKey);
          groupBuckets.remove(scopedGroupKey);
        } else {
          groupBuckets.getOrDefault(scopedGroupKey, Set.of()).remove(bucket);
        }
      } else {

        Set<String> finalRemainingArns =
            MinioGroupState.minusBucketArns(
                groupState.scanGroupBucketArns(ctx.dataClient(), bucket), bucket);
        if (finalRemainingArns.isEmpty()) {
          try {
            groupState.deleteUserIdempotently(ctx.adminClient(), accessKey);
            groupState.removeCannedPolicyIdempotently(
                ctx.adminClient(), POLICY_PREFIX + SlotNameDeriver.hexOf(bucket));
          } catch (Exception adminFailure) {
            logDeprovisionDirty(req, bucket, adminFailure);
            throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, adminFailure);
          }
        }
      }
    }
    groupState.slotToBucket().remove(req.slotId());
    groupState.slotToGroupFor(instanceName).remove(req.slotId());
    log.info(
        "[minio-driver] deprovision ok: slotId={}, instance={}, bucket={}",
        req.slotId(),
        instanceName,
        bucket);
  }

  private void logDeprovisionDirty(ShellRequest req, String bucket, Exception adminFailure) {
    log.error(
        "[minio-driver] deprovision group state cleanup failed, keeping dirty mapping slotId={}→bucket={} for retry (retry is idempotent: policy overwrite + user/policy idempotent delete + skip if bucket already deleted)",
        req.slotId(),
        bucket,
        adminFailure);
  }

  @Override
  public String snapshot(ShellRequest req) {
    MinioClient dataClient = clients.dataClientFor(requireShellInstance(req));
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    return snapshotOps.takeSnapshot(dataClient, bucket, req.slotId(), req.instance().name());
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {

    snapshotOps.decodeSnapshot(snapshotRef);
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    MinioClient dataClient = clients.dataClientFor(requireShellInstance(req));
    try {
      MinioBucketOps.ensureBucket(dataClient, bucket);
      MinioBucketOps.emptyBucket(dataClient, bucket);
      log.info(
          "[minio-driver] restore (admin step) ok: slotId={}, bucket={}, ref={}",
          req.slotId(),
          bucket,
          snapshotRef);
    } catch (Exception e) {
      log.error(
          "[minio-driver] restore (admin step) failed: slotId={}, bucket={}, ref={}",
          req.slotId(),
          bucket,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    MinioSnapshotCodec.Decoded decoded = snapshotOps.decodeSnapshot(snapshotRef);
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    MinioClient slotClient =
        MinioClient.builder()
            .endpoint(MinioInstanceClients.slotBaseUrl(req))
            .credentials(req.slotCredentials().username(), req.slotCredentials().password())
            .build();
    snapshotOps.restoreAll(slotClient, bucket, decoded, req.slotId(), snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    MinioClient dataClient = probeDataClient(slot);
    try {
      dataClient.listBuckets();
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
    } catch (Exception e) {
      log.warn("[minio-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "DOWN", Instant.now());
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    String bucket =
        slot.resourceName() == null
            ? null
            : MinioBucketSuffixValidator.validate(slot.resourceName(), "resourceName");
    MinioClient dataClient = probeDataClient(slot);
    try {
      long count = 0;
      long totalBytes = 0;
      for (Result<Item> result :
          dataClient.listObjects(
              ListObjectsArgs.builder().bucket(bucket).recursive(true).build())) {
        count++;
        totalBytes += result.get().size();
      }
      return new ProbeResult.StatsProbe(
          slot.slotId(), count, readableBytes(totalBytes), Map.of("bucket", bucket));
    } catch (Exception e) {
      log.warn("[minio-driver] probeStats failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  private static String readableBytes(long bytes) {
    if (bytes < 1024) {
      return bytes + "b";
    }
    String[] units = {"k", "m", "g", "t"};
    long divisor = 1024;
    for (int i = 0; i < units.length; i++) {

      if (bytes < divisor * 1024 || i == units.length - 1) {
        return String.format("%.1f%sb", bytes / (double) divisor, units[i]);
      }
      divisor *= 1024;
    }
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "unreachable");
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  private static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  private MinioClient probeDataClient(Slot slot) {
    return clients.dataClientFor(requireInstance(slot));
  }

  private InstanceHandle requireInstance(Slot slot) {
    InstanceDescriptor instance = slot.instance();
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return catalog.require(CATEGORY_ID, instance.name());
  }

  private InstanceContext contextFor(InstanceHandle instance) {
    return new InstanceContext(
        clients.dataClientFor(instance),
        clients.adminClientFor(instance),
        groupState.groupsFor(instance));
  }

  private void rollbackAcquire(
      InstanceContext ctx,
      String instanceName,
      String tenantId,
      String accessKey,
      String policyName,
      boolean newGroup,
      Set<String> existingBuckets,
      String bucket,
      boolean bucketCreated,
      Exception cause) {
    log.error(
        "[minio-driver] acquire failed, rolling back: instance={}, group={}, newGroup={}, bucket={}, bucketCreated={}",
        instanceName,
        accessKey,
        newGroup,
        bucket,
        bucketCreated,
        cause);
    if (bucketCreated) {

      try {
        MinioBucketOps.emptyAndRemoveBucket(ctx.dataClient(), bucket);
      } catch (Exception bucketCleanupFailure) {
        log.error(
            "[minio-driver] acquire rollback failed to delete bucket (orphan bucket may remain, manual cleanup required): bucket={}",
            bucket,
            bucketCleanupFailure);
      }
    }
    if (newGroup) {
      adminClientQuietly(
          () -> ctx.adminClient().removeCannedPolicy(policyName),
          "acquire rollback delete policy",
          policyName);
      adminClientQuietly(
          () -> ctx.adminClient().deleteUser(accessKey), "acquire rollback delete user", accessKey);
      ctx.groups().abandonGroup(accessKey, tenantId);
    } else {

      adminClientQuietly(
          () ->
              ctx.adminClient()
                  .addCannedPolicy(
                      policyName,
                      MinioGroupState.policyJson(
                          MinioGroupState.bucketArns(existingBuckets, null))),
          "acquire rollback restore policy",
          policyName);
    }
  }

  private void adminClientQuietly(AdminAction action, String what, String target) {
    try {
      action.run();
    } catch (Exception e) {
      log.error("[minio-driver] {} failed: target={}", what, target, e);
    }
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "MinioAdminClient methods have varying checked-exception surfaces; the uniform Exception surface is caught by adminClientQuietly and logged as error")
  @FunctionalInterface
  private interface AdminAction {
    void run() throws Exception;
  }

  Map<String, String> debugGroupsByAccessKey() {
    return groupState.debugGroupsByAccessKey();
  }

  Map<String, String> debugSlotToBucket() {
    return groupState.debugSlotToBucket();
  }

  Map<String, String> debugSlotToGroup() {
    return groupState.debugSlotToGroup();
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
