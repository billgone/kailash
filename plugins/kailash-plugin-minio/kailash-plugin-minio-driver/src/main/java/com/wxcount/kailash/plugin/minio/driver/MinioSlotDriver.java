/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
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
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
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

  private final CredentialGroupMembership groupMembership;

  private final MinioPluginProperties properties;

  private final MinioInstanceClients clients;

  private final MinioGroupState groupState;

  private final MinioSnapshotOps snapshotOps;

  public MinioSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MinioPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        MinioInstanceClients::adminDataClient,
        MinioInstanceClients::adminAdminClient);
  }

  public MinioSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MinioPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, MinioClient> dataClientFactory,
      Function<InstanceHandle, MinioAdminClient> adminClientFactory) {
    this.catalog = catalog;
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.properties = properties;
    this.snapshotOps = new MinioSnapshotOps(snapshotStore, properties);
    this.clients = new MinioInstanceClients(dataClientFactory, adminClientFactory);
    this.groupState = new MinioGroupState();
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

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

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    ShellSpec spec = req.spec();
    InstanceHandle instance = requireShellInstance(req);
    MinioConnection connection = MinioInstanceClients.connectionOf(instance);
    InstanceContext ctx = contextFor(instance);
    String suffix = spec.suffix();
    ReentrantLock lock = MinioGroupState.lockFor(instance);
    lock.lock();
    try {
      GroupMembership membership = joinGroup(req, ctx);
      String accessKey = membership.username();
      String secretKey = membership.password();
      String hex = membership.groupHex();
      String policyName = POLICY_PREFIX + hex;
      String bucket = SlotNameDeriver.GROUP_PREFIX + hex + "-" + suffix;
      Set<String> existingBuckets = Set.of();
      boolean[] policyTouched = {false};
      java.util.concurrent.atomic.AtomicBoolean accountCreated =
          new java.util.concurrent.atomic.AtomicBoolean(membership.reuse());
      boolean bucketCreated = false;
      try {
        existingBuckets = scanBuckets(ctx, hex);
        if (membership.createAccount()) {
          String adminAccessKey =
              instance.adminCredentials() == null ? null : instance.adminCredentials().username();
          groupState.createNewGroupOnInstance(
              ctx,
              spec,
              adminAccessKey,
              accessKey,
              secretKey,
              policyName,
              existingBuckets,
              bucket,
              () -> {
                policyTouched[0] = true;
              },
              () -> {
                accountCreated.set(true);
                if (membership.shared()) {
                  groupMembership.confirm(req.credentialGroupId(), req.slotId(), secretKey, hex);
                }
              });
        } else {
          policyTouched[0] = true;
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
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        leaveGroup(req, membership, accountCreated.get());
        throw e;
      } catch (Exception e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        rollbackAcquire(
            ctx,
            req,
            membership,
            policyName,
            existingBuckets,
            bucket,
            bucketCreated,
            accountCreated.get(),
            policyTouched[0],
            e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[minio-driver] acquire ok: slotId={}, instance={}, group={}, bucket={}",
            req.slotId(),
            instance.name(),
            accessKey,
            bucket);
      }
      logLifecycle(
          "acquire",
          req,
          bucket,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new AcquireResult(new SlotCredentials(accessKey, secretKey, null), bucket, connection);
    } finally {
      lock.unlock();
    }
  }

  private GroupMembership joinGroup(ShellRequest req, InstanceContext ctx) {
    SlotCredentials requested = req.spec().requestedCredentials();
    if (req.credentialGroupId() == null) {
      String hex = groupState.deriveGroupHex(ctx, req.slotId());
      SlotCredentials credentials =
          requested != null
              ? requested
              : new SlotCredentials(
                  USER_PREFIX + hex, UUID.randomUUID().toString().replace("-", ""), null);
      return new GroupMembership(
          true, false, false, credentials.username(), credentials.password(), hex);
    }
    CredentialGroupJoinResult result =
        groupMembership.join(
            req.credentialGroupId(),
            req.slotId(),
            requested == null
                ? UUID.randomUUID().toString().replace("-", "")
                : requested.password());
    if (result.decision() == CredentialGroupJoinDecision.IN_PROGRESS) {
      throw new CredentialGroupInProgressException(req.credentialGroupId(), req.slotId());
    }
    boolean create = result.decision() == CredentialGroupJoinDecision.CREATE;
    String hex = create ? groupState.deriveGroupHex(ctx, req.slotId()) : result.groupHex();
    if (!create && hex == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "shared credential group join returned no group hex (missing group hex)");
    }
    return new GroupMembership(
        create,
        result.decision() == CredentialGroupJoinDecision.REUSE,
        true,
        result.username(),
        result.password(),
        hex);
  }

  private Set<String> scanBuckets(InstanceContext ctx, String hex) {
    try {
      return groupState.scanGroupBucketNames(ctx.dataClient(), hex);
    } catch (Exception e) {
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  private void leaveGroup(ShellRequest req, GroupMembership membership, boolean accountCreated) {
    if (membership.shared()) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
    }
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    if (payload == null) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    if (!(payload instanceof MinioSeedPayload minioSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be MinioSeedPayload for minio, got: " + payload.getClass().getName());
    }
    if (minioSeed.entries().isEmpty()) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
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
      if (log.isDebugEnabled()) {
        log.debug(
            "[minio-driver] provision ok: slotId={}, bucket={}, entries={}, identity=slot",
            req.slotId(),
            bucket,
            minioSeed.entries().size());
      }
    } catch (Exception e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[minio-driver] provision failed: slotId={}, bucket={}", req.slotId(), bucket, e);

      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    if (req.credentialGroupId() != null
        && ("minio-bucket-" + req.slotId()).equals(req.resourceName())) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), false);
      logLifecycle(
          "deprovision",
          req,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return;
    }
    InstanceHandle instance = requireShellInstance(req);
    InstanceContext ctx = contextFor(instance);
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    String accessKey = requireSlotUsername(req);
    try {
      MinioBucketOps.emptyAndRemoveBucket(ctx.dataClient(), bucket);
    } catch (Exception e) {
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[minio-driver] deprovision failed: slotId={}, bucket={}", req.slotId(), bucket, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    ReentrantLock lock = MinioGroupState.lockFor(instance);
    lock.lock();
    try {
      String hex = SlotNameDeriver.hexOf(bucket);
      Set<String> remainingArns;
      try {
        remainingArns =
            MinioGroupState.minusBucketArns(
                MinioGroupState.bucketArns(
                    groupState.scanGroupBucketNames(ctx.dataClient(), hex), null),
                bucket);
      } catch (Exception e) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
      }
      try {
        if (!remainingArns.isEmpty()) {
          ctx.adminClient()
              .addCannedPolicy(POLICY_PREFIX + hex, MinioGroupState.policyJson(remainingArns));
        }
      } catch (Exception adminFailure) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            adminFailure);
        logDeprovisionDirty(req, bucket, adminFailure);
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, adminFailure);
      }
      boolean last;
      try {
        CredentialGroupLeaveResult result =
            req.credentialGroupId() == null
                ? new CredentialGroupLeaveResult(true, List.of())
                : groupMembership.leave(req.credentialGroupId(), req.slotId(), true);
        last = result.last();
      } catch (NotFoundException missingGroup) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            missingGroup);
        last = true;
      }
      if (last) {
        try {
          groupState.deleteUserIdempotently(ctx.adminClient(), accessKey);
          groupState.removeCannedPolicyIdempotently(ctx.adminClient(), POLICY_PREFIX + hex);
        } catch (Exception adminFailure) {
          logLifecycle(
              "deprovision",
              req,
              "FAILURE",
              (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
              adminFailure);
          logDeprovisionDirty(req, bucket, adminFailure);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, adminFailure);
        }
      }
    } finally {
      lock.unlock();
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[minio-driver] deprovision ok: slotId={}, instance={}, bucket={}",
          req.slotId(),
          instance.name(),
          bucket);
    }
  }

  private static String requireSlotUsername(ShellRequest req) {
    if (req.slotUsername() == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "minio deprovision cannot locate credential group: requires slotUsername, slotId="
              + req.slotId());
    }
    return req.slotUsername();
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
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      MinioClient dataClient = clients.dataClientFor(requireShellInstance(req));
      String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
      return snapshotOps.takeSnapshot(dataClient, bucket, req.slotId(), req.instance().name());
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "snapshot",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);

    snapshotOps.decodeSnapshot(snapshotRef);
    String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
    MinioClient dataClient = clients.dataClientFor(requireShellInstance(req));
    try {
      MinioBucketOps.ensureBucket(dataClient, bucket);
      MinioBucketOps.emptyBucket(dataClient, bucket);
      if (log.isDebugEnabled()) {
        log.debug(
            "[minio-driver] restore (admin step) ok: slotId={}, bucket={}, ref={}",
            req.slotId(),
            bucket,
            snapshotRef);
      }
    } catch (Exception e) {
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      log.error(
          "[minio-driver] restore (admin step) failed: slotId={}, bucket={}, ref={}",
          req.slotId(),
          bucket,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
    logLifecycle(
        "restoreSameNamespace",
        req,
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      MinioSnapshotCodec.Decoded decoded = snapshotOps.decodeSnapshot(snapshotRef);
      String bucket = MinioBucketSuffixValidator.validate(req.resourceName(), "resourceName");
      MinioClient slotClient =
          MinioClient.builder()
              .endpoint(MinioInstanceClients.slotBaseUrl(req))
              .credentials(req.slotCredentials().username(), req.slotCredentials().password())
              .build();
      snapshotOps.restoreAll(slotClient, bucket, decoded, req.slotId(), snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      restoreSameNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreCrossNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreCrossNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      restoreSameNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreCrossNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreCrossNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeHealth", slot, "START", 0L, null);
    MinioClient dataClient = probeDataClient(slot);
    try {
      dataClient.listBuckets();
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
    } catch (Exception e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[minio-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "DOWN", Instant.now());
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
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
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(
          slot.slotId(), count, readableBytes(totalBytes), Map.of("bucket", bucket));
    } catch (Exception e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[minio-driver] probeStats failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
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
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeLogs", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeLogs",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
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
    return new InstanceContext(clients.dataClientFor(instance), clients.adminClientFor(instance));
  }

  private record GroupMembership(
      boolean createAccount,
      boolean reuse,
      boolean shared,
      String username,
      String password,
      String groupHex) {}

  private void rollbackAcquire(
      InstanceContext ctx,
      ShellRequest req,
      GroupMembership membership,
      String policyName,
      Set<String> existingBuckets,
      String bucket,
      boolean bucketCreated,
      boolean accountCreated,
      boolean policyTouched,
      Exception cause) {
    log.error(
        "[minio-driver] acquire failed, rolling back: slotId={}, group={}, bucket={}, createAccount={}",
        req.slotId(),
        membership.username(),
        bucket,
        membership.createAccount(),
        cause);
    if (bucketCreated) {
      try {
        MinioBucketOps.emptyAndRemoveBucket(ctx.dataClient(), bucket);
      } catch (Exception cleanupFailure) {
        log.error(
            "[minio-driver] acquire rollback failed to delete bucket: bucket={}",
            bucket,
            cleanupFailure);
      }
    }
    boolean last = !membership.shared();
    if (membership.shared()) {
      try {
        last = groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated).last();
      } catch (NotFoundException missingGroup) {
        last = true;
      } catch (RuntimeException leaveFailure) {
        log.error(
            "[minio-driver] acquire rollback leave failed: slotId={}, credentialGroupId={}",
            req.slotId(),
            req.credentialGroupId(),
            leaveFailure);
        last = false;
      }
    }
    if (last) {
      if (policyTouched) {
        adminClientQuietly(
            () -> groupState.removeCannedPolicyIdempotently(ctx.adminClient(), policyName),
            "acquire rollback delete policy",
            policyName);
      }
      if (accountCreated) {
        adminClientQuietly(
            () -> groupState.deleteUserIdempotently(ctx.adminClient(), membership.username()),
            "acquire rollback delete user",
            membership.username());
      }
    } else if (policyTouched) {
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

  private void logLifecycle(
      String operation,
      ShellRequest req,
      String resourceName,
      String outcome,
      long durationMs,
      Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        resourceName,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, ShellRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, SeedRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, Slot slot, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        slot.slotId(),
        slot.instance() == null ? null : slot.instance().name(),
        slot.resourceName(),
        null,
        null,
        slot.instance() == null ? null : slot.instance().agentId(),
        null,
        durationMs,
        failure);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  private void logLifecycle(
      String operation,
      String outcome,
      String slotId,
      String instanceName,
      String resourceName,
      String requestId,
      String operationId,
      String agentId,
      Long attempt,
      long durationMs,
      Throwable failure) {
    if (failure == null) {
      log.info(
          "[minio-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome);
    } else {
      log.error(
          "[minio-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={} errorType={} errorReason={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome,
          failure.getClass().getSimpleName(),
          safeFailureReason(failure));
    }
  }

  private static String safeFailureReason(Throwable failure) {
    if (failure instanceof BaseException base) {
      return base.getCode();
    }
    if (failure instanceof SQLException sql && sql.getSQLState() != null) {
      return sql.getSQLState();
    }
    if (failure instanceof UnsupportedOperationException) {
      return "unsupported_operation";
    }
    return "unclassified";
  }
}
