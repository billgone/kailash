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
import com.wxcount.common.exception.InternalErrorException;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentMap;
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

  private final EsSnapshotOps snapshotOps;

  public ElasticsearchSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      EsPluginProperties properties,
      SnapshotStore snapshotStore) {
    this.catalog = catalog;
    this.properties = properties;
    this.runtime = new EsRuntime();
    this.security = new EsSecurity(this.runtime);
    this.indices = new EsIndices(this.runtime);
    this.groupState = new EsGroupState(groupStore, CATEGORY_ID);
    this.snapshotOps = new EsSnapshotOps(this.runtime, snapshotStore, properties);
  }

  public ElasticsearchSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      EsPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, ElasticsearchClient> clientFactory,
      Function<InstanceHandle, ExecutorService> executorFactory) {
    this.catalog = catalog;
    this.properties = properties;
    this.runtime = new EsRuntime(clientFactory, executorFactory);
    this.security = new EsSecurity(this.runtime);
    this.indices = new EsIndices(this.runtime);
    this.groupState = new EsGroupState(groupStore, CATEGORY_ID);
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
    ShellSpec spec = req.spec();

    String suffix =
        spec.suffix() == null ? null : EsIndexSuffixValidator.validate(spec.suffix(), "suffix");

    InstanceHandle instance = requireShellInstance(req);

    EsConnection connection = EsRuntime.connectionOf(instance);
    ElasticsearchClient client = runtime.clientFor(instance);
    CredentialGroupRegistry groups = groupState.groupsFor(instance);
    ConcurrentMap<String, String> groupHexes = groupState.groupHexesFor(instance.name());

    return groupState.withLock(
        () -> {

          String tenantId = req.tenantId();
          String[] derivedHex = new String[1];
          CredentialGroupRegistry.GroupMembership membership =
              groups.joinGroup(
                  spec.requestedCredentials(),
                  () -> deriveDefaultGroupCredentials(req, client, instance, derivedHex),
                  tenantId);
          boolean newGroup = membership.newGroup();
          String username = membership.username();

          EsSecurity.validateSecurityName(username, "username");
          String role =
              EsSecurity.validateSecurityName(EsSecurity.roleNameOf(username), "role name");
          rejectForeignUserIfExists(spec, groups, instance, membership, tenantId);

          String groupHex;
          if (newGroup) {
            groupHex =
                spec.requestedCredentials() == null
                    ? derivedHex[0]
                    : resolveNewGroupHex(req, client, instance);
          } else {
            groupHex =
                groupState.resolveReuseGroupHex(instance.name(), tenantId, username, groupHexes);
          }

          String index = EsIndices.deriveIndexName(groupHex, suffix);
          indices.rejectIndexNameCollision(instance, client, index, suffix);
          applySecurityObjectsOrRollback(
              instance, client, groups, index, membership, role, groupHex, tenantId);
          groups.confirmJoin(username, tenantId);
          if (newGroup) {
            groupState.persistNewGroupHex(instance, tenantId, username, groupHex, groupHexes);
          }
          log.info(
              "[es-driver] acquire ok: slotId={}, instance={}, user={}, role={}, index={}",
              req.slotId(),
              instance.name(),
              username,
              role,
              index);

          return new AcquireResult(
              new SlotCredentials(username, membership.password(), null), index, connection);
        });
  }

  private SlotCredentials deriveDefaultGroupCredentials(
      ShellRequest req, ElasticsearchClient client, InstanceHandle instance, String[] derivedHex) {
    String groupHex =
        SlotNameDeriver.hexOf(
            SlotNameDeriver.derive(req.slotId(), null, c -> groupHexInUse(client, instance, c)));
    derivedHex[0] = groupHex;
    return new SlotCredentials(
        EsSecurity.USER_PREFIX + groupHex, UUID.randomUUID().toString().replace("-", ""), null);
  }

  private void rejectForeignUserIfExists(
      ShellSpec spec,
      CredentialGroupRegistry groups,
      InstanceHandle instance,
      CredentialGroupRegistry.GroupMembership membership,
      String tenantId) {
    if (membership.newGroup()
        && spec.requestedCredentials() != null
        && security.userExists(instance, membership.username())) {
      groups.abandonGroup(membership.username(), tenantId);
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

  private void applySecurityObjectsOrRollback(
      InstanceHandle instance,
      ElasticsearchClient client,
      CredentialGroupRegistry groups,
      String index,
      CredentialGroupRegistry.GroupMembership membership,
      String role,
      String groupHex,
      String tenantId) {
    try {
      runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {

            if (membership.newGroup()) {
              security.putRole(
                  instance, role, Set.of(SlotNameDeriver.GROUP_PREFIX + groupHex + "-*"));
              security.putUser(instance, membership.username(), membership.password(), role);
            }
            return null;
          });
    } catch (Exception e) {
      rollbackAcquire(instance, client, groups, index, membership, role, tenantId, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  @SuppressWarnings("PMD.ExceptionAsFlowControl")
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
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
              log.info("[es-driver] template installed (admin): template={}", install.finalName());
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
      log.info(
          "[es-driver] provision slotId={}, index={}, seedDocs={}, templates={}, identity=slot",
          req.slotId(),
          indexName,
          docs.size(),
          esSeed.templates().size());
    } catch (Exception e) {
      log.error("[es-driver] provision failed, slotId={}, index={}", req.slotId(), indexName, e);

      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @SuppressWarnings("PMD.ExceptionAsFlowControl")
  @Override
  public void deprovision(ShellRequest req) {
    String index = req.resourceName();
    String username = requireSlotUsername(req);
    String role = EsSecurity.roleNameOf(username);
    InstanceHandle instance = requireShellInstance(req);
    ElasticsearchClient client = runtime.clientFor(instance);
    CredentialGroupRegistry groups = groupState.groupsFor(instance);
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
      log.error("[es-driver] deprovision failed, slotId={}, index={}", req.slotId(), index, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    boolean recoveryPath =
        groupState.withLock(
            () -> {
              String tenantId = req.tenantId();
              boolean groupEmpty;
              try {
                groupEmpty = groups.leaveGroup(username, tenantId);
              } catch (SystemException groupMissing) {

                log.info(
                    "[es-driver] deprovision group-row-missing recovery: group {} not in store (e.g. meta DB rebuilt while broker user/role remains), idempotent DELETE user/role",
                    username);
                try {
                  runtime.submitFor(
                      instance,
                      SlotErrorCode.DEPROVISION_FAILED,
                      EsRuntime.AWAIT_LIGHT_SECONDS,
                      () -> {
                        security.deleteSecurityQuietly(instance, "user", username);
                        security.deleteSecurityQuietly(instance, "role", role);
                        EsIndices.deleteGroupNamespaceIndices(client, req.slotId(), index);
                        EsIndices.deleteGroupNamespaceTemplates(client, req.slotId(), index);
                        return null;
                      });
                } catch (Exception e) {
                  log.error(
                      "[es-driver] deprovision group-row-missing recovery group cleanup failed (orphan user/role/index may remain, manual cleanup needed): user={}, role={}",
                      username,
                      role,
                      e);
                  throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
                }
                groupState.removeGroupHex(instance.name(), tenantId, username);
                log.info(
                    "[es-driver] deprovision ok (group-row-missing recovery path): slotId={}, user={}, role={}, index={}",
                    req.slotId(),
                    username,
                    role,
                    index);
                return Boolean.TRUE;
              }

              if (groupEmpty) {
                try {
                  runtime.submitFor(
                      instance,
                      SlotErrorCode.DEPROVISION_FAILED,
                      EsRuntime.AWAIT_LIGHT_SECONDS,
                      () -> {
                        security.deleteSecurityQuietly(instance, "user", username);
                        security.deleteSecurityQuietly(instance, "role", role);
                        EsIndices.deleteGroupNamespaceIndices(client, req.slotId(), index);
                        EsIndices.deleteGroupNamespaceTemplates(client, req.slotId(), index);
                        return null;
                      });
                  groupState.removeGroupHex(instance.name(), tenantId, username);
                } catch (Exception e) {
                  log.error(
                      "[es-driver] deprovision group state cleanup failed (orphan user/role may remain, manual cleanup needed): user={}, role={}",
                      username,
                      role,
                      e);
                  throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
                }
              }
              return Boolean.FALSE;
            });
    if (!recoveryPath) {
      log.info(
          "[es-driver] deprovision ok: slotId={}, user={}, role={}, index={}",
          req.slotId(),
          username,
          role,
          index);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    return snapshotOps.snapshot(req);
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {

  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    snapshotOps.restoreSameNamespace(req, snapshotRef);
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
      return future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      if (future != null) {
        future.cancel(true);
      }
      log.warn("[es-driver] probeHealth timed out, slotId={}", slot.slotId());
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "red", Instant.now());
    } catch (BadRequestException | InternalErrorException e) {

      throw e;
    } catch (Exception e) {
      log.warn("[es-driver] probeHealth failed, slotId={}", slot.slotId(), e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "red", Instant.now());
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {

    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0, List.of());
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {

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
      return future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      if (future != null) {
        future.cancel(true);
      }
      log.warn("[es-driver] probeStats timed out, slotId={}", slot.slotId());
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    } catch (BadRequestException | InternalErrorException e) {

      throw e;
    } catch (Exception e) {
      log.warn("[es-driver] probeStats failed, slotId={}", slot.slotId(), e);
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

  private void rollbackAcquire(
      InstanceHandle instance,
      ElasticsearchClient client,
      CredentialGroupRegistry groups,
      String index,
      CredentialGroupRegistry.GroupMembership membership,
      String role,
      String tenantId,
      Exception cause) {
    log.error(
        "[es-driver] acquire failed, rolling back: user={}, role={}, index={}, newGroup={}",
        membership.username(),
        role,
        index,
        membership.newGroup(),
        cause);
    try {
      runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {
            EsIndices.deleteIndexIfExists(client, slotIdPlaceholder(), index);
            return null;
          });
    } catch (Exception cleanupFailure) {
      log.error(
          "[es-driver] acquire rollback delete index failed (orphan index may remain, manual cleanup needed): index={}",
          index,
          cleanupFailure);
    }
    if (membership.newGroup()) {

      try {
        runtime.submitFor(
            instance,
            SlotErrorCode.PROVISION_FAILED,
            EsRuntime.AWAIT_LIGHT_SECONDS,
            () -> {
              security.deleteSecurityQuietly(instance, "user", membership.username());
              return null;
            });
      } catch (Exception cleanupFailure) {
        log.error(
            "[es-driver] acquire rollback delete user failed (orphan user may remain, manual cleanup needed): user={}",
            membership.username(),
            cleanupFailure);
      }
      try {
        runtime.submitFor(
            instance,
            SlotErrorCode.PROVISION_FAILED,
            EsRuntime.AWAIT_LIGHT_SECONDS,
            () -> {
              security.deleteSecurityQuietly(instance, "role", role);
              return null;
            });
      } catch (Exception cleanupFailure) {
        log.error(
            "[es-driver] acquire rollback delete role failed (orphan role may remain, manual cleanup needed): role={}",
            role,
            cleanupFailure);
      }
      groups.abandonGroup(membership.username(), tenantId);
      groupState.removeGroupHex(instance.name(), tenantId, membership.username());
    }

  }

  private static String slotIdPlaceholder() {
    return "rollback";
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
