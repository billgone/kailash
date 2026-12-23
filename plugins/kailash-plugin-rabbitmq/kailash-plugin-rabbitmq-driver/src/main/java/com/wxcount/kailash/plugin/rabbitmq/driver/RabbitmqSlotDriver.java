/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqConnection;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqIdentifierValidator;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedPayload;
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
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.ExcessiveImports"})
@Slf4j
public class RabbitmqSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "rabbitmq";

  static final String VHOST_PREFIX = "kg-";

  static final String USER_PREFIX = "ku_";

  static final String SNAPSHOT_REF_PREFIX = "rabbitmq-snap-";

  private final Object lock = new Object();

  private final InstanceCatalog catalog;

  private final CredentialGroupStore groupStore;

  private final RabbitmqPluginProperties properties;

  private final ConcurrentMap<InstanceHandle, RabbitmqAdmin> adminByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, RabbitmqAdmin> adminFactory;

  private final RabbitmqTopologyApplier applier;

  private final ConcurrentMap<String, CredentialGroupRegistry> groupsByInstance =
      new ConcurrentHashMap<>();

  private final SnapshotStore snapshotStore;

  public RabbitmqSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      RabbitmqPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        RabbitmqAdmin::new,
        new RabbitmqTopologyApplier());
  }

  public RabbitmqSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      RabbitmqPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, RabbitmqAdmin> adminFactory,
      RabbitmqTopologyApplier applier) {
    this.catalog = catalog;
    this.groupStore = groupStore;
    this.properties = properties;
    this.snapshotStore = snapshotStore;
    this.adminFactory = adminFactory;
    this.applier = applier;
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
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    return RabbitmqProbe.probeInstanceHealth(instance, this::adminFor);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "rabbitmq driver does not support precreateResource=false (acquire always creates a vhost resource shell)");
    }
    String suffix = spec.suffix();
    boolean hasSuffix = suffix != null && !suffix.isEmpty();
    if (hasSuffix) {
      RabbitmqIdentifierValidator.validateSuffix(suffix, "suffix");
    }
    String normalizedSuffix = hasSuffix ? suffix : null;
    InstanceHandle instance = requireShellInstance(req);

    AmqpEndpoint address = AmqpEndpoint.parse(instance.endpoint());
    RabbitmqAdmin admin = adminFor(instance);
    CredentialGroupRegistry groups = groupsFor(req.instance());

    synchronized (lock) {
      String tenantId = req.tenantId();
      CredentialGroupRegistry.GroupMembership membership =
          joinGroupOrReuse(admin, groups, req, spec, tenantId);

      String vhost = null;
      try {

        ensureForeignAccountAbsent(membership, admin, spec);
        vhost = deriveVhostShell(admin, req, normalizedSuffix);
        createVhostShell(admin, vhost);
        ensureGroupUser(membership, admin);
        grantAndConfirm(membership, admin, groups, vhost, tenantId);
      } catch (BadRequestException e) {

        abandonNewGroupRow(groups, membership, tenantId);
        throw e;
      } catch (RuntimeException e) {

        rollbackAcquire(admin, groups, req.slotId(), vhost, membership, tenantId, e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      log.info(
          "[rabbitmq-driver] acquire ok: slotId={}, instance={}, user={}, vhost={}",
          req.slotId(),
          req.instance().name(),
          membership.username(),
          vhost);

      return new AcquireResult(
          new SlotCredentials(membership.username(), membership.password(), null),
          vhost,
          new RabbitmqConnection(
              "amqp", address.host(), address.port(), vhost, instance.managementUrl()));
    }
  }

  private static CredentialGroupRegistry.GroupMembership joinGroupOrReuse(
      RabbitmqAdmin admin,
      CredentialGroupRegistry groups,
      ShellRequest req,
      ShellSpec spec,
      String tenantId) {
    return groups.joinGroup(
        spec.requestedCredentials(),
        () -> {
          String userName =
              USER_PREFIX
                  + SlotNameDeriver.hexOf(
                      SlotNameDeriver.derive(req.slotId(), null, c -> userExists(admin, c)));
          return new SlotCredentials(userName, UUID.randomUUID().toString().replace("-", ""), null);
        },
        tenantId);
  }

  private static void ensureForeignAccountAbsent(
      CredentialGroupRegistry.GroupMembership membership, RabbitmqAdmin admin, ShellSpec spec) {
    if (membership.newGroup()
        && spec.requestedCredentials() != null
        && admin.userExists(spec.requestedCredentials().username())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "requestedCredentials.username already exists on the instance (foreign or"
              + " infrastructure account): "
              + spec.requestedCredentials().username());
    }
  }

  private static String deriveVhostShell(
      RabbitmqAdmin admin, ShellRequest req, String normalizedSuffix) {
    return SlotNameDeriver.derive(req.slotId(), normalizedSuffix, admin::vhostExists);
  }

  private static void createVhostShell(RabbitmqAdmin admin, String vhost) {
    admin.createVhost(vhost);
  }

  private static void ensureGroupUser(
      CredentialGroupRegistry.GroupMembership membership, RabbitmqAdmin admin) {
    if (membership.newGroup()) {
      admin.createUser(membership.username(), membership.password().toCharArray());
    }
  }

  private static void grantAndConfirm(
      CredentialGroupRegistry.GroupMembership membership,
      RabbitmqAdmin admin,
      CredentialGroupRegistry groups,
      String vhost,
      String tenantId) {
    admin.grantFullPermissions(vhost, membership.username());
    groups.confirmJoin(membership.username(), tenantId);
  }

  private static void abandonNewGroupRow(
      CredentialGroupRegistry groups,
      CredentialGroupRegistry.GroupMembership membership,
      String tenantId) {
    if (membership.newGroup()) {
      groups.abandonGroup(membership.username(), tenantId);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public void deprovision(ShellRequest req) {
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    String username = requireSlotUsername(req);
    RabbitmqAdmin admin = adminFor(requireShellInstance(req));
    CredentialGroupRegistry groups = groupsFor(req.instance());
    try {
      admin.deleteVhostIfExists(vhost);
    } catch (RuntimeException e) {
      log.error(
          "[rabbitmq-driver] deprovision failed: slotId={}, vhost={}", req.slotId(), vhost, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    synchronized (lock) {
      boolean groupEmpty;
      try {
        groupEmpty = groups.leaveGroup(username, req.tenantId());
      } catch (SystemException groupMissing) {
        deleteUserForMissingGroupRow(admin, req, username, vhost);
        return;
      }
      if (groupEmpty) {
        try {
          admin.deleteUserIfExists(username);
        } catch (RuntimeException e) {

          log.error(
              "[rabbitmq-driver] deprovision delete user failed (orphan user may remain, manual cleanup required): user={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
    }
    log.info(
        "[rabbitmq-driver] deprovision ok: slotId={}, user={}, vhost={}",
        req.slotId(),
        username,
        vhost);
  }

  private void deleteUserForMissingGroupRow(
      RabbitmqAdmin admin, ShellRequest req, String username, String vhost) {
    log.info(
        "[rabbitmq-driver] deprovision group-row-missing recovery: group {} not in store (e.g. meta DB rebuilt while broker user remains), idempotent delete user",
        username);
    try {
      admin.deleteUserIfExists(username);
    } catch (RuntimeException e) {
      log.error(
          "[rabbitmq-driver] deprovision group-row-missing recovery delete user failed (orphan user may remain, manual cleanup required): user={}",
          username,
          e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    log.info(
        "[rabbitmq-driver] deprovision ok (group-row-missing recovery path): slotId={}, user={}, vhost={}",
        req.slotId(),
        username,
        vhost);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof RabbitmqSeedPayload rabbitSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be RabbitmqSeedPayload for rabbitmq, got: "
              + payload.getClass().getName());
    }
    if (rabbitSeed.exchanges().isEmpty()
        && rabbitSeed.queues().isEmpty()
        && rabbitSeed.bindings().isEmpty()) {
      return;
    }
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");

    try {
      applier.apply(req, RabbitmqTopologyApplier.topologyOf(rabbitSeed));
      log.info(
          "[rabbitmq-driver] provision ok: slotId={}, vhost={}, exchanges={}, queues={}, bindings={}, identity=slot",
          req.slotId(),
          vhost,
          rabbitSeed.exchanges().size(),
          rabbitSeed.queues().size(),
          rabbitSeed.bindings().size());
    } catch (Exception e) {
      log.error("[rabbitmq-driver] provision failed: slotId={}, vhost={}", req.slotId(), vhost, e);

      if (e instanceof RuntimeException re) {
        throw re;
      }
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    RabbitmqAdmin admin = adminFor(requireShellInstance(req));
    String ref = SNAPSHOT_REF_PREFIX + UUID.randomUUID();
    try {
      RabbitmqSnapshot snap =
          new RabbitmqSnapshot(
              req.slotId(),
              req.instance().name(),
              vhost,
              admin.listDeclaredExchanges(vhost),
              admin.listDeclaredQueues(vhost),
              admin.listDeclaredBindings(vhost));
      snapshotStore.save(ref, RabbitmqSnapshotCodec.encode(snap));
      log.info(
          "[rabbitmq-driver] snapshot ok: slotId={}, vhost={}, ref={}, exchanges={}, queues={}, bindings={}",
          req.slotId(),
          vhost,
          ref,
          snap.exchanges().size(),
          snap.queues().size(),
          snap.bindings().size());
      return ref;
    } catch (RuntimeException e) {
      log.error("[rabbitmq-driver] snapshot failed: slotId={}, vhost={}", req.slotId(), vhost, e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {

    decodeSnapshot(snapshotRef);
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    RabbitmqAdmin admin = adminFor(requireShellInstance(req));
    try {
      for (RabbitmqTopology.QueueDecl q : admin.listDeclaredQueues(vhost)) {
        admin.deleteQueue(vhost, q.name());
      }
      for (RabbitmqTopology.ExchangeDecl e : admin.listDeclaredExchanges(vhost)) {
        admin.deleteExchange(vhost, e.name());
      }
      log.info(
          "[rabbitmq-driver] restore (admin step) ok: slotId={}, vhost={}, ref={}",
          req.slotId(),
          vhost,
          snapshotRef);
    } catch (RuntimeException e) {
      log.error(
          "[rabbitmq-driver] restore (admin step) failed: slotId={}, vhost={}, ref={}",
          req.slotId(),
          vhost,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    RabbitmqSnapshot snap = decodeSnapshot(snapshotRef);
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    try {

      applier.apply(req, new RabbitmqTopology(snap.exchanges(), snap.queues(), snap.bindings()));
      log.info(
          "[rabbitmq-driver] restore (slot step) ok: slotId={}, vhost={}, ref={}, identity=slot",
          req.slotId(),
          vhost,
          snapshotRef);
    } catch (Exception e) {
      log.error(
          "[rabbitmq-driver] restore (slot step) failed: slotId={}, vhost={}, ref={}",
          req.slotId(),
          vhost,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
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

  private RabbitmqSnapshot decodeSnapshot(String snapshotRef) {
    try {
      return RabbitmqSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return RabbitmqProbe.probeHealth(slot, this::adminFor);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return RabbitmqProbe.probeLogs(req, page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return RabbitmqProbe.probeStats(slot, this::adminFor);
  }

  private static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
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

  private RabbitmqAdmin adminFor(Slot slot) {
    return adminFor(requireInstance(slot));
  }

  private RabbitmqAdmin adminFor(InstanceHandle instance) {
    return adminByInstance.computeIfAbsent(instance, adminFactory);
  }

  private CredentialGroupRegistry groupsFor(InstanceHandle instance) {
    String instanceName = instance.name();
    return groupsByInstance.computeIfAbsent(
        instanceName, k -> new CredentialGroupRegistry(CATEGORY_ID, k, groupStore));
  }

  private static boolean userExists(RabbitmqAdmin admin, String candidateFullName) {
    return admin.userExists(USER_PREFIX + SlotNameDeriver.hexOf(candidateFullName));
  }

  private static String requireSlotUsername(ShellRequest req) {
    if (req.slotUsername() == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "rabbitmq deprovision cannot locate credential group: slotId="
              + req.slotId()
              + " has no slot username (engine should carry the acquired username so deprovision works after restart)");
    }
    return req.slotUsername();
  }

  private static void rollbackAcquire(
      RabbitmqAdmin admin,
      CredentialGroupRegistry groups,
      String slotId,
      String vhost,
      CredentialGroupRegistry.GroupMembership membership,
      String tenantId,
      RuntimeException cause) {
    log.error(
        "[rabbitmq-driver] acquire failed, rolling back: slotId={}, user={}, vhost={}, newGroup={}",
        slotId,
        membership.username(),
        vhost,
        membership.newGroup(),
        cause);
    if (vhost != null) {
      try {
        admin.deleteVhostIfExists(vhost);
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[rabbitmq-driver] acquire rollback failed to delete vhost (orphan vhost may remain, manual cleanup required): vhost={}",
            vhost,
            cleanupFailure);
      }
    }
    if (membership.newGroup()) {
      try {
        admin.deleteUserIfExists(membership.username());
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[rabbitmq-driver] acquire rollback failed to delete user (orphan user may remain, manual cleanup required): user={}",
            membership.username(),
            cleanupFailure);
      }
      groups.abandonGroup(membership.username(), tenantId);
    }
  }

  record AmqpEndpoint(String host, Integer port) {

    static AmqpEndpoint parse(String endpoint) {
      java.net.URI uri;
      try {
        uri = new java.net.URI(endpoint);
      } catch (java.net.URISyntaxException e) {
        throw badEndpoint(endpoint, e.getMessage());
      }
      if (!"amqp".equals(uri.getScheme())) {
        throw badEndpoint(endpoint, "scheme must be amqp");
      }
      if (uri.getHost() == null || uri.getHost().isEmpty()) {
        throw badEndpoint(endpoint, "missing host");
      }
      if (uri.getPort() < 0) {
        throw badEndpoint(endpoint, "missing port (registered form is amqp://<host>:<port>)");
      }
      return new AmqpEndpoint(uri.getHost(), uri.getPort());
    }

    private static BadRequestException badEndpoint(String endpoint, String detail) {
      return new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid rabbitmq instance endpoint: " + detail + ": " + endpoint);
    }
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
