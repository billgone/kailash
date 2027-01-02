/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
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

  private static final int LOCK_STRIPE_COUNT = 256;

  private static final ReentrantLock[] GROUP_LOCKS = new ReentrantLock[LOCK_STRIPE_COUNT];

  static {
    for (int i = 0; i < GROUP_LOCKS.length; i++) {
      GROUP_LOCKS[i] = new ReentrantLock();
    }
  }

  static ReentrantLock groupLockFor(InstanceHandle instance) {
    return GROUP_LOCKS[Math.floorMod(instance.name().hashCode(), LOCK_STRIPE_COUNT)];
  }

  private final InstanceCatalog catalog;

  private final CredentialGroupMembership groupMembership;

  private final RabbitmqPluginProperties properties;

  private final ConcurrentMap<InstanceHandle, RabbitmqAdmin> adminByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, RabbitmqAdmin> adminFactory;

  private final RabbitmqTopologyApplier applier;

  private final SnapshotStore snapshotStore;

  public RabbitmqSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      RabbitmqPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        RabbitmqAdmin::new,
        new RabbitmqTopologyApplier());
  }

  public RabbitmqSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      RabbitmqPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, RabbitmqAdmin> adminFactory,
      RabbitmqTopologyApplier applier) {
    this.catalog = catalog;
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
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

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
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
    ReentrantLock lock = groupLockFor(instance);
    lock.lock();
    try {
      GroupMembership membership = joinGroupOrReuse(admin, req, spec);
      java.util.concurrent.atomic.AtomicBoolean accountCreated =
          new java.util.concurrent.atomic.AtomicBoolean(membership.reuse());

      String vhost = null;
      try {

        ensureForeignAccountAbsent(membership, admin, spec);
        vhost = deriveVhostShell(admin, req, normalizedSuffix);
        createVhostShell(admin, vhost);
        ensureGroupUser(membership, admin, req, accountCreated);
        grantAndConfirm(membership, admin, vhost);
      } catch (BadRequestException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

        leaveGroup(req, membership, accountCreated.get());
        throw e;
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

        rollbackAcquire(admin, req, vhost, membership, accountCreated.get(), e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[rabbitmq-driver] acquire ok: slotId={}, instance={}, user={}, vhost={}",
            req.slotId(),
            req.instance().name(),
            membership.username(),
            vhost);
      }

      logLifecycle(
          "acquire",
          req,
          vhost,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new AcquireResult(
          new SlotCredentials(membership.username(), membership.password(), null),
          vhost,
          new RabbitmqConnection(
              "amqp", address.host(), address.port(), vhost, instance.managementUrl()));
    } finally {
      lock.unlock();
    }
  }

  private GroupMembership joinGroupOrReuse(RabbitmqAdmin admin, ShellRequest req, ShellSpec spec) {
    SlotCredentials requested = spec.requestedCredentials();
    if (req.credentialGroupId() == null) {
      SlotCredentials credentials =
          requested != null
              ? requested
              : new SlotCredentials(
                  USER_PREFIX
                      + SlotNameDeriver.hexOf(
                          SlotNameDeriver.derive(req.slotId(), null, c -> userExists(admin, c))),
                  UUID.randomUUID().toString().replace("-", ""),
                  null);
      return new GroupMembership(
          true, false, false, credentials.username(), credentials.password());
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
    return new GroupMembership(
        create,
        result.decision() == CredentialGroupJoinDecision.REUSE,
        true,
        result.username(),
        result.password());
  }

  private static void ensureForeignAccountAbsent(
      GroupMembership membership, RabbitmqAdmin admin, ShellSpec spec) {
    if (membership.createAccount()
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

  private void ensureGroupUser(
      GroupMembership membership,
      RabbitmqAdmin admin,
      ShellRequest req,
      java.util.concurrent.atomic.AtomicBoolean accountCreated) {
    if (membership.createAccount()) {
      admin.createUser(membership.username(), membership.password().toCharArray());
      accountCreated.set(true);
      if (membership.shared()) {
        groupMembership.confirm(req.credentialGroupId(), req.slotId(), membership.password(), null);
      }
    }
  }

  private static void grantAndConfirm(
      GroupMembership membership, RabbitmqAdmin admin, String vhost) {
    admin.grantFullPermissions(vhost, membership.username());
  }

  private void leaveGroup(ShellRequest req, GroupMembership membership, boolean accountCreated) {
    if (membership.shared()) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    if (req.credentialGroupId() != null
        && ("rabbitmq-pending-" + req.slotId()).equals(req.resourceName())) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), false);
      logLifecycle(
          "deprovision",
          req,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return;
    }
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    String username = requireSlotUsername(req);
    InstanceHandle instance = requireShellInstance(req);
    RabbitmqAdmin admin = adminFor(instance);
    try {
      admin.deleteVhostIfExists(vhost);
    } catch (RuntimeException e) {
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error(
          "[rabbitmq-driver] deprovision failed: slotId={}, vhost={}", req.slotId(), vhost, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    ReentrantLock lock = groupLockFor(instance);
    lock.lock();
    try {
      boolean groupEmpty;
      try {
        CredentialGroupLeaveResult result =
            req.credentialGroupId() == null
                ? new CredentialGroupLeaveResult(true, List.of())
                : groupMembership.leave(req.credentialGroupId(), req.slotId(), true);
        groupEmpty = result.last();
      } catch (NotFoundException groupMissing) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            groupMissing);
        deleteUserForMissingGroupRow(admin, req, username, vhost);
        logLifecycle(
            "deprovision",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return;
      }
      if (groupEmpty) {
        try {
          admin.deleteUserIfExists(username);
        } catch (RuntimeException e) {
          logLifecycle(
              "deprovision",
              req,
              "FAILURE",
              (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
              e);

          log.error(
              "[rabbitmq-driver] deprovision delete user failed (orphan user may remain, manual cleanup required): user={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
    } finally {
      lock.unlock();
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[rabbitmq-driver] deprovision ok: slotId={}, user={}, vhost={}",
          req.slotId(),
          username,
          vhost);
    }
  }

  private void deleteUserForMissingGroupRow(
      RabbitmqAdmin admin, ShellRequest req, String username, String vhost) {
    if (log.isDebugEnabled()) {
      log.debug(
          "[rabbitmq-driver] deprovision group-row-missing recovery: credential group {} not found (e.g. meta DB rebuilt while broker user remains), idempotent delete user",
          username);
    }
    try {
      admin.deleteUserIfExists(username);
    } catch (RuntimeException e) {
      log.error(
          "[rabbitmq-driver] deprovision group-row-missing recovery delete user failed (orphan user may remain, manual cleanup required): user={}",
          username,
          e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[rabbitmq-driver] deprovision ok (group-row-missing recovery path): slotId={}, user={}, vhost={}",
          req.slotId(),
          username,
          vhost);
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
    if (!(payload instanceof RabbitmqSeedPayload rabbitSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be RabbitmqSeedPayload for rabbitmq, got: "
              + payload.getClass().getName());
    }
    if (rabbitSeed.exchanges().isEmpty()
        && rabbitSeed.queues().isEmpty()
        && rabbitSeed.bindings().isEmpty()) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");

    try {
      applier.apply(req, RabbitmqTopologyApplier.topologyOf(rabbitSeed));
      if (log.isDebugEnabled()) {
        log.debug(
            "[rabbitmq-driver] provision ok: slotId={}, vhost={}, exchanges={}, queues={}, bindings={}, identity=slot",
            req.slotId(),
            vhost,
            rabbitSeed.exchanges().size(),
            rabbitSeed.queues().size(),
            rabbitSeed.bindings().size());
      }
    } catch (Exception e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[rabbitmq-driver] provision failed: slotId={}, vhost={}", req.slotId(), vhost, e);

      if (e instanceof RuntimeException re) {
        throw re;
      }
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);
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
      if (log.isDebugEnabled()) {
        log.debug(
            "[rabbitmq-driver] snapshot ok: slotId={}, vhost={}, ref={}, exchanges={}, queues={}, bindings={}",
            req.slotId(),
            vhost,
            ref,
            snap.exchanges().size(),
            snap.queues().size(),
            snap.bindings().size());
      }
      logLifecycle(
          "snapshot", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return ref;
    } catch (RuntimeException e) {
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[rabbitmq-driver] snapshot failed: slotId={}, vhost={}", req.slotId(), vhost, e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);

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
      if (log.isDebugEnabled()) {
        log.debug(
            "[rabbitmq-driver] restore (admin step) ok: slotId={}, vhost={}, ref={}",
            req.slotId(),
            vhost,
            snapshotRef);
      }
    } catch (RuntimeException e) {
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      log.error(
          "[rabbitmq-driver] restore (admin step) failed: slotId={}, vhost={}, ref={}",
          req.slotId(),
          vhost,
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
    RabbitmqSnapshot snap = decodeSnapshot(snapshotRef);
    String vhost =
        RabbitmqIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    try {

      applier.apply(req, new RabbitmqTopology(snap.exchanges(), snap.queues(), snap.bindings()));
      if (log.isDebugEnabled()) {
        log.debug(
            "[rabbitmq-driver] restore (slot step) ok: slotId={}, vhost={}, ref={}, identity=slot",
            req.slotId(),
            vhost,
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
          "[rabbitmq-driver] restore (slot step) failed: slotId={}, vhost={}, ref={}",
          req.slotId(),
          vhost,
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
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeHealth", slot, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return RabbitmqProbe.probeHealth(slot, this::adminFor);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeHealth",
            slot,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return RabbitmqProbe.probeLogs(req, page, size, query);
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
    boolean lifecycleFailed = false;
    try {
      return RabbitmqProbe.probeStats(slot, this::adminFor);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeStats",
            slot,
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

  private record GroupMembership(
      boolean createAccount, boolean reuse, boolean shared, String username, String password) {}

  private void rollbackAcquire(
      RabbitmqAdmin admin,
      ShellRequest req,
      String vhost,
      GroupMembership membership,
      boolean accountCreated,
      RuntimeException cause) {
    log.error(
        "[rabbitmq-driver] acquire failed, rolling back: slotId={}, user={}, vhost={}, createAccount={}",
        req.slotId(),
        membership.username(),
        vhost,
        membership.createAccount(),
        cause);
    if (vhost != null) {
      try {
        admin.deleteVhostIfExists(vhost);
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[rabbitmq-driver] acquire rollback failed to delete vhost: vhost={}",
            vhost,
            cleanupFailure);
      }
    }
    if (!membership.shared()) {
      deleteUserAfterFailedDerivedAcquire(admin, membership.username());
      return;
    }
    boolean last;
    try {
      CredentialGroupLeaveResult result =
          groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
      last = result.last();
    } catch (NotFoundException missingGroup) {
      last = true;
    } catch (RuntimeException leaveFailure) {
      log.error(
          "[rabbitmq-driver] acquire rollback leave failed: slotId={}, credentialGroupId={}",
          req.slotId(),
          req.credentialGroupId(),
          leaveFailure);
      last = false;
    }
    if (last) {
      deleteUserAfterFailedDerivedAcquire(admin, membership.username());
    }
  }

  private void deleteUserAfterFailedDerivedAcquire(RabbitmqAdmin admin, String username) {
    try {
      admin.deleteUserIfExists(username);
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[rabbitmq-driver] acquire rollback failed to delete user: user={}",
          username,
          cleanupFailure);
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
          "[rabbitmq-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
          "[rabbitmq-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
