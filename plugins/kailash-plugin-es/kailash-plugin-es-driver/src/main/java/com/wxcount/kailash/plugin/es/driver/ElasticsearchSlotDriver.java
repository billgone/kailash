/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch.cluster.HealthResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.IndexOperation;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.es.EsConnection;
import com.wxcount.kailash.plugin.es.EsIndexSuffixValidator;
import com.wxcount.kailash.plugin.es.EsSeedPayload;
import com.wxcount.kailash.plugin.es.EsSlotSpec;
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
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

@Slf4j

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.CloseResource"})
public class ElasticsearchSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "elasticsearch";

  static final int PROBE_TIMEOUT_SECONDS = 10;

  private final InstanceCatalog catalog;

  private final EsPluginProperties properties;

  private final EsRuntime runtime;

  private final EsSecurity security;

  private final EsIndices indices;

  private final EsGroupState groupState;

  private final CredentialGroupMembership groupMembership;

  private final EsSnapshotOps snapshotOps;

  public ElasticsearchSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      EsPluginProperties properties,
      SnapshotStore snapshotStore) {
    this.catalog = catalog;
    this.properties = properties;
    this.runtime = new EsRuntime();
    this.security = new EsSecurity(this.runtime);
    this.indices = new EsIndices(this.runtime);
    this.groupState = new EsGroupState();
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.snapshotOps = new EsSnapshotOps(this.runtime, snapshotStore, properties);
  }

  public ElasticsearchSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      EsPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, ElasticsearchClient> clientFactory,
      Function<InstanceHandle, ExecutorService> executorFactory) {
    this.catalog = catalog;
    this.properties = properties;
    this.runtime = new EsRuntime(clientFactory, executorFactory);
    this.security = new EsSecurity(this.runtime);
    this.indices = new EsIndices(this.runtime);
    this.groupState = new EsGroupState();
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.snapshotOps = new EsSnapshotOps(this.runtime, snapshotStore, properties);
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
    return List.of("9.*");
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
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {

    EsRuntime.requireParseableEndpoint(instance);

    Future<HealthStatus> future = null;
    try {
      future =
          runtime
              .executorFor(instance)
              .submit(() -> runtime.clientFor(instance).cluster().health().status());
      HealthStatus status = future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      return InstanceHealth.up("cluster health: " + status.jsonValue());
    } catch (TimeoutException e) {

      if (future != null) {
        future.cancel(true);
      }
      log.warn(
          "[es-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          "timed out after " + PROBE_TIMEOUT_SECONDS + "s",
          e);
      return InstanceHealth.down(
          "cluster health failed: timed out after " + PROBE_TIMEOUT_SECONDS + "s");
    } catch (BadRequestException e) {

      throw e;
    } catch (InterruptedException e) {

      Thread.currentThread().interrupt();
      log.warn(
          "[es-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          "interrupted",
          e);
      return InstanceHealth.down("cluster health probe interrupted");
    } catch (Exception e) {
      log.warn(
          "[es-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("cluster health failed: " + e.getMessage());
    }
  }

  static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  private static String requireSlotUsername(ShellRequest req) {
    if (req.slotUsername() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + req.slotId()
              + " has no slot username (engine should carry the acquired username)");
    }
    return req.slotUsername();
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

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    ShellSpec spec = req.spec();
    String suffix =
        spec.suffix() == null ? null : EsIndexSuffixValidator.validate(spec.suffix(), "suffix");
    InstanceHandle instance = requireShellInstance(req);
    EsConnection connection = EsRuntime.connectionOf(instance);
    ElasticsearchClient client = runtime.clientFor(instance);
    AcquireResult result;
    try {
      result =
          groupState.withLock(
              instance,
              () -> {
                if (spec.requestedCredentials() != null) {
                  EsSecurity.validateSecurityName(
                      spec.requestedCredentials().username(), "username");
                }
                GroupMembership membership = joinGroup(req, client, instance);
                String username = membership.username();
                EsSecurity.validateSecurityName(username, "username");
                String role =
                    EsSecurity.validateSecurityName(EsSecurity.roleNameOf(username), "role name");
                java.util.concurrent.atomic.AtomicBoolean accountCreated =
                    new java.util.concurrent.atomic.AtomicBoolean(membership.reuse());
                String actualIndex = null;
                try {
                  rejectForeignUserIfExists(spec, instance, membership);
                  String groupHex =
                      membership.createAccount()
                          ? (spec.requestedCredentials() == null
                              ? membership.groupHex()
                              : resolveNewGroupHex(req, client, instance))
                          : membership.groupHex();
                  if (groupHex == null) {
                    throw new SystemException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "shared credential group join returned no group hex (missing group hex)");
                  }
                  actualIndex = EsIndices.deriveIndexName(groupHex, suffix);
                  String index = actualIndex;
                  indices.rejectIndexNameCollision(instance, client, index, suffix);
                  applySecurityObjects(instance, membership, role, groupHex);
                  accountCreated.set(true);
                  if (membership.shared() && membership.createAccount()) {
                    groupMembership.confirm(
                        req.credentialGroupId(), req.slotId(), membership.password(), groupHex);
                  }
                  if (log.isDebugEnabled()) {
                    log.debug(
                        "[es-driver] acquire ok: slotId={}, instance={}, user={}, role={}, index={}",
                        req.slotId(),
                        instance.name(),
                        username,
                        role,
                        index);
                  }
                  return new AcquireResult(
                      new SlotCredentials(username, membership.password(), null),
                      index,
                      connection);
                } catch (BadRequestException e) {
                  leaveGroup(req, membership, accountCreated.get());
                  throw e;
                } catch (RuntimeException e) {
                  rollbackAcquire(
                      instance,
                      client,
                      req,
                      actualIndex,
                      membership,
                      role,
                      accountCreated.get(),
                      e);
                  throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
                }
              });
    } catch (RuntimeException | Error e) {
      logLifecycle(
          "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    }
    logLifecycle(
        "acquire",
        req,
        result.resourceName(),
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
    return result;
  }

  private GroupMembership joinGroup(
      ShellRequest req, ElasticsearchClient client, InstanceHandle instance) {
    SlotCredentials requested = req.spec().requestedCredentials();
    if (req.credentialGroupId() == null) {
      String groupHex =
          SlotNameDeriver.hexOf(
              SlotNameDeriver.derive(req.slotId(), null, c -> groupHexInUse(client, instance, c)));
      SlotCredentials credentials =
          requested != null
              ? requested
              : new SlotCredentials(
                  EsSecurity.USER_PREFIX + groupHex,
                  UUID.randomUUID().toString().replace("-", ""),
                  null);
      return new GroupMembership(
          true, false, false, credentials.username(), credentials.password(), groupHex);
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
    String groupHex =
        create
            ? SlotNameDeriver.hexOf(
                SlotNameDeriver.derive(req.slotId(), null, c -> groupHexInUse(client, instance, c)))
            : result.groupHex();
    if (!create && groupHex == null) {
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
        groupHex);
  }

  private void leaveGroup(ShellRequest req, GroupMembership membership, boolean accountCreated) {
    if (membership.shared()) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
    }
  }

  private void rejectForeignUserIfExists(
      ShellSpec spec, InstanceHandle instance, GroupMembership membership) {
    if (membership.createAccount()
        && spec.requestedCredentials() != null
        && security.userExists(instance, membership.username())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "requestedCredentials.username already exists on the instance (foreign or"
              + " infrastructure account): "
              + membership.username());
    }
  }

  private String resolveNewGroupHex(
      ShellRequest req, ElasticsearchClient client, InstanceHandle instance) {
    return SlotNameDeriver.hexOf(
        SlotNameDeriver.derive(req.slotId(), null, c -> groupHexInUse(client, instance, c)));
  }

  private void applySecurityObjects(
      InstanceHandle instance, GroupMembership membership, String role, String groupHex) {
    if (!membership.createAccount()) {
      return;
    }
    runtime.submitFor(
        instance,
        SlotErrorCode.PROVISION_FAILED,
        EsRuntime.AWAIT_LIGHT_SECONDS,
        () -> {
          security.putRole(instance, role, Set.of(SlotNameDeriver.GROUP_PREFIX + groupHex + "-*"));
          security.putUser(instance, membership.username(), membership.password(), role);
          return null;
        });
  }

  @Override
  @SuppressWarnings("PMD.ExceptionAsFlowControl")
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    if (payload == null) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    if (!(payload instanceof EsSeedPayload esSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be EsSeedPayload for elasticsearch, got: "
              + payload.getClass().getName());
    }
    String indexName = req.resourceName();
    List<Map<String, Object>> docs = esSeed.seedDocs();

    JsonNode indexConfig = esSeed.indexConfig();

    final List<EsIndices.TemplateInstall> templateInstalls;
    if (esSeed.templates().isEmpty()) {
      templateInstalls = List.of();
    } else {
      if (req.instance() == null) {
        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "slot " + req.slotId() + " declares templates but has no bound instance");
      }
      templateInstalls =
          EsIndices.validateTemplateInstalls(
              EsIndices.groupHexOf(req.resourceName()), esSeed.templates());
    }

    ElasticsearchClient client = EsRuntime.slotClientFor(req);
    try {
      runtime.submitFor(
          req.instance(),
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LONG_IO_SECONDS,
          () -> {

            for (EsIndices.TemplateInstall install : templateInstalls) {
              EsRuntime.RawResponse resp =
                  EsRuntime.performRawRequest(
                      req.instance(),
                      "PUT",
                      "/_index_template/" + install.finalName(),
                      install.body());
              if (resp.status() >= 300) {
                throw new InternalErrorException(
                    SlotErrorCode.PROVISION_FAILED,
                    "install template failed: HTTP "
                        + resp.status()
                        + " template="
                        + install.finalName());
              }
              if (log.isDebugEnabled()) {
                log.debug(
                    "[es-driver] template installed (admin): template={}", install.finalName());
              }
            }

            EsIndices.ensureIndex(indexName, indexConfig, client, req);
            if (docs.isEmpty()) {
              return null;
            }

            ElasticsearchClient bulkClient =
                EsRuntime.slotClientFor(req, EsRuntime.LONG_IO_TIMEOUT_CONFIG);
            List<BulkOperation> operations = new ArrayList<>(docs.size());
            for (Map<String, Object> doc : docs) {
              operations.add(
                  BulkOperation.of(
                      o -> o.index(IndexOperation.of(i -> i.index(indexName).document(doc)))));
            }
            BulkResponse response = bulkClient.bulk(BulkRequest.of(b -> b.operations(operations)));
            if (response.errors()) {
              throw new InternalErrorException(
                  SlotErrorCode.PROVISION_FAILED,
                  "bulk provision failed: " + response.items().size() + " items");
            }
            client.indices().refresh(r -> r.index(indexName));
            return null;
          });
      if (log.isDebugEnabled()) {
        log.debug(
            "[es-driver] provision slotId={}, index={}, seedDocs={}, templates={}, identity=slot",
            req.slotId(),
            indexName,
            docs.size(),
            esSeed.templates().size());
      }
    } catch (Exception e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[es-driver] provision failed, slotId={}, index={}", req.slotId(), indexName, e);

      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    if (req.credentialGroupId() != null
        && ("es-pending-" + req.slotId()).equals(req.resourceName())) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), false);
      logLifecycle(
          "deprovision",
          req,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return;
    }
    String index = req.resourceName();
    String username = requireSlotUsername(req);
    String role = EsSecurity.roleNameOf(username);
    InstanceHandle instance = requireShellInstance(req);
    ElasticsearchClient client = runtime.clientFor(instance);
    try {
      runtime.submitFor(
          instance,
          SlotErrorCode.DEPROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {
            EsIndices.deleteIndexIfExists(client, req.slotId(), index);
            return null;
          });
    } catch (Exception e) {
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[es-driver] deprovision failed, slotId={}, index={}", req.slotId(), index, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    groupState.withLock(
        instance,
        () -> {
          boolean last;
          try {
            CredentialGroupLeaveResult result =
                req.credentialGroupId() == null
                    ? new CredentialGroupLeaveResult(true, List.of())
                    : groupMembership.leave(req.credentialGroupId(), req.slotId(), true);
            last = result.last();
          } catch (NotFoundException missingGroup) {
            last = true;
          }
          if (last) {
            cleanupSharedObjects(instance, client, req.slotId(), index, username, role);
          }
          return null;
        });
    if (log.isDebugEnabled()) {
      log.debug(
          "[es-driver] deprovision ok: slotId={}, user={}, role={}, index={}",
          req.slotId(),
          username,
          role,
          index);
    }
  }

  private static void attemptCleanup(RuntimeException[] failure, Runnable action) {
    try {
      action.run();
    } catch (RuntimeException e) {
      if (failure[0] == null) {
        failure[0] = e;
      } else {
        failure[0].addSuppressed(e);
      }
    }
  }

  private void cleanupSharedObjects(
      InstanceHandle instance,
      ElasticsearchClient client,
      String slotId,
      String index,
      String username,
      String role) {
    try {
      runtime.submitFor(
          instance,
          SlotErrorCode.DEPROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {
            RuntimeException[] failure = {null};
            attemptCleanup(
                failure, () -> security.deleteSecurityQuietly(instance, "user", username));
            attemptCleanup(failure, () -> security.deleteSecurityQuietly(instance, "role", role));
            attemptCleanup(
                failure, () -> EsIndices.deleteGroupNamespaceIndices(client, slotId, index));
            attemptCleanup(
                failure, () -> EsIndices.deleteGroupNamespaceTemplates(client, slotId, index));
            if (failure[0] != null) {
              throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, failure[0]);
            }
            return null;
          });
    } catch (Exception e) {
      log.error(
          "[es-driver] deprovision group cleanup failed: user={}, role={}", username, role, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return snapshotOps.snapshot(req);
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
      snapshotOps.restoreSameNamespace(req, snapshotRef);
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

    Future<ProbeResult.HealthProbe> future = null;
    try {
      InstanceHandle instance = requireInstance(slot);
      ElasticsearchClient client = runtime.clientFor(instance);
      future =
          runtime
              .executorFor(instance)
              .submit(
                  () -> {
                    HealthResponse resp = client.cluster().health();
                    HealthStatus status = resp.status();
                    String healthStr = status.jsonValue();
                    return new ProbeResult.HealthProbe(
                        slot.slotId(), slot.status(), healthStr, Instant.now());
                  });
      ProbeResult.HealthProbe result = future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return result;
    } catch (TimeoutException e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      if (future != null) {
        future.cancel(true);
      }
      log.warn("[es-driver] probeHealth timed out, slotId={}", slot.slotId());
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "red", Instant.now());
    } catch (BadRequestException | InternalErrorException e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

      throw e;
    } catch (Exception e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[es-driver] probeHealth failed, slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "red", Instant.now());
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {

      return new ProbeResult.LogsProbe(req.slotId(), page, size, 0, List.of());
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

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);

    Future<ProbeResult.StatsProbe> future = null;
    try {
      InstanceHandle instance = requireInstance(slot);
      ElasticsearchClient client = runtime.clientFor(instance);
      future =
          runtime
              .executorFor(instance)
              .submit(
                  () -> {
                    long count = client.count(c -> c.index(slot.resourceName())).count();
                    return new ProbeResult.StatsProbe(slot.slotId(), count, "0b", Map.of());
                  });
      ProbeResult.StatsProbe result = future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return result;
    } catch (TimeoutException e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      if (future != null) {
        future.cancel(true);
      }
      log.warn("[es-driver] probeStats timed out, slotId={}", slot.slotId());
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    } catch (BadRequestException | InternalErrorException e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

      throw e;
    } catch (Exception e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[es-driver] probeStats failed, slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  private boolean groupHexInUse(
      ElasticsearchClient client, InstanceHandle instance, String candidateFullName) {
    String hex = SlotNameDeriver.hexOf(candidateFullName);
    if (security.userExists(instance, EsSecurity.USER_PREFIX + hex)) {
      return true;
    }

    try {
      return runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () ->
              client
                  .indices()
                  .exists(
                      e -> e.index(SlotNameDeriver.GROUP_PREFIX + hex + "-*").allowNoIndices(false))
                  .value());
    } catch (Exception e) {
      log.error("[es-driver] groupHexInUse index-prefix probe failed, hex={}", hex, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  private record GroupMembership(
      boolean createAccount,
      boolean reuse,
      boolean shared,
      String username,
      String password,
      String groupHex) {}

  private void rollbackAcquire(
      InstanceHandle instance,
      ElasticsearchClient client,
      ShellRequest req,
      String index,
      GroupMembership membership,
      String role,
      boolean accountCreated,
      Exception cause) {
    log.error(
        "[es-driver] acquire failed, rolling back: slotId={}, user={}, role={}, index={}, createAccount={}",
        req.slotId(),
        membership.username(),
        role,
        index,
        membership.createAccount(),
        cause);
    try {
      runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {
            EsIndices.deleteIndexIfExists(client, req.slotId(), index);
            return null;
          });
    } catch (Exception cleanupFailure) {
      log.error(
          "[es-driver] acquire rollback delete index failed: index={}", index, cleanupFailure);
    }
    boolean last = !membership.shared();
    if (membership.shared()) {
      try {
        last = groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated).last();
      } catch (NotFoundException missingGroup) {
        last = true;
      } catch (RuntimeException leaveFailure) {
        log.error(
            "[es-driver] acquire rollback leave failed: slotId={}, credentialGroupId={}",
            req.slotId(),
            req.credentialGroupId(),
            leaveFailure);
        last = false;
      }
    }
    if (last) {
      try {
        cleanupSharedObjects(instance, client, req.slotId(), index, membership.username(), role);
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[es-driver] acquire rollback group cleanup failed: user={}, role={}",
            membership.username(),
            role,
            cleanupFailure);
      }
    }
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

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
          "[es-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
          "[es-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
