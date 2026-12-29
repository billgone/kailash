/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.service.AgentRegistryService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.placement.service.AgentPlacementMeta;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentRegistryFacade {

  private static final int PROBE_DETAIL_MAX_LENGTH = 256;

  private final AgentRegistryService agentRegistryService;
  private final InstanceService instanceService;
  private final UserManagementService userManagementService;
  private final AgentOperationProperties properties;
  private final EmbeddedAgentProperties embeddedProperties;
  private final AuditService auditService;
  private final ObjectFactory<AgentRegistryFacade> self;
  private final ProductVersion engineVersion;

  public AgentRegistryFacade(
      AgentRegistryService agentRegistryService,
      InstanceService instanceService,
      UserManagementService userManagementService,
      AgentOperationProperties properties,
      EmbeddedAgentProperties embeddedProperties,
      AuditService auditService,
      ObjectFactory<AgentRegistryFacade> self,
      ProductVersion engineVersion) {
    this.agentRegistryService = agentRegistryService;
    this.instanceService = instanceService;
    this.userManagementService = userManagementService;
    this.properties = properties;
    this.embeddedProperties = embeddedProperties;
    this.auditService = auditService;
    this.self = self;
    this.engineVersion = engineVersion;
  }

  public AgentMessages.RegisterResponse register(
      AuthContext.CurrentUser principal, AgentMessages.RegisterRequest request) {
    Authz.requireAgentOrRoot(principal, "agent register");
    ProductVersion agent = ProductVersion.parse(request.agentVersion());
    if (agent.isNewerThan(engineVersion)) {
      log.warn(
          "[agent-registry] register rejected: agent version {} is newer than engine version {}, agentId={}",
          agent,
          engineVersion,
          principal.username());
      throw new ConflictException(
          AgentErrorCode.AGENT_VERSION_INCOMPATIBLE,
          "agent version "
              + agent
              + " is newer than the control plane version "
              + engineVersion
              + " (field agentVersion); the control plane refuses agents newer than itself — upgrade the"
              + " control plane to at least "
              + agent
              + ", then restart the agent");
    }
    if (!agent.equals(engineVersion)) {
      log.info(
          "[agent-registry] register accepted with an older agent version, agentId={}, agentVersion={}, engineVersion={}",
          principal.username(),
          agent,
          engineVersion);
    }
    PlacementDeclaration placement = resolvePlacementDeclaration(request.instances());
    AccountOwnership ownership = resolveOwnership(principal);
    requireSiteMatrix(ownership, placement.site());
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : request.instances()) {
      instanceService.validateAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          spec.supportedVersions());
    }
    try {
      self.getObject()
          .registerInTransaction(
              principal.username(),
              ownership.pool(),
              ownership.tenantId(),
              placement.site(),
              placement.weight(),
              request.instances());
    } catch (ConflictException e) {

      auditInstanceOwnershipConflict(principal.username(), request.instances(), e);
      throw e;
    }
    return new AgentMessages.RegisterResponse(
        engineVersion.toString(), properties.getHeartbeatInterval().toSeconds());
  }

  public void registerEmbedded(AgentMessages.RegisterRequest request) {
    PlacementDeclaration placement = resolvePlacementDeclaration(request.instances());

    AccountOwnership ownership = new AccountOwnership(AgentPlacementMeta.POOL_PROVIDER, null);
    requireSiteMatrix(ownership, placement.site());
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : request.instances()) {
      instanceService.validateAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          spec.supportedVersions());
    }
    try {
      self.getObject()
          .registerInTransaction(
              embeddedProperties.getEmbeddedId(),
              ownership.pool(),
              ownership.tenantId(),
              placement.site(),
              placement.weight(),
              request.instances());
    } catch (ConflictException e) {

      auditInstanceOwnershipConflict(embeddedProperties.getEmbeddedId(), request.instances(), e);
      throw e;
    }
  }

  @Transactional
  public void registerInTransaction(
      String agentId,
      String pool,
      String tenantId,
      String site,
      double weight,
      List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances) {
    Instant now = Instant.now();
    agentRegistryService.upsertAgent(agentId, pool, tenantId, site, weight, now);

    agentRegistryService.findAgentForUpdate(agentId);

    Set<String> reportedKeys = new HashSet<>();
    List<RegisterStep> steps = new ArrayList<>();
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : instances) {
      reportedKeys.add(instanceKey(spec.category(), spec.name()));
      steps.add(new RegisterStep(spec.name(), spec.category(), spec));
    }
    int removedCount = 0;
    for (InstanceEntity existing : instanceService.listAgentInstances(agentId)) {
      if (!reportedKeys.contains(instanceKey(existing.getCategory(), existing.getName()))) {
        steps.add(new RegisterStep(existing.getName(), existing.getCategory(), null));
      }
    }
    steps.sort(Comparator.comparing(RegisterStep::name).thenComparing(RegisterStep::category));

    List<String> recoveredFromDown = new ArrayList<>();
    for (RegisterStep step : steps) {
      if (step.spec() != null) {
        AgentMessages.RegisterRequest.AgentInstanceSpec spec = step.spec();
        InstanceService.RegisteredInstanceHealth prior =
            instanceService.persistAgentInstance(
                spec.category(),
                spec.name(),
                spec.version(),
                spec.endpoint(),
                spec.managementUrl(),
                spec.capacity(),
                spec.supportedVersions(),
                agentId,
                tenantId,
                site);
        if (!prior.wasHealthy()) {
          recordInstanceHealthChange(
              spec.category(),
              spec.name(),
              agentId,
              agentId,
              false,
              0,
              registerFlipContext(prior.previousAgentId()));
        }
        if (prior.wasDownMarked()) {

          recoveredFromDown.add(instanceKey(spec.category(), spec.name()));
        }
        auditService.record(
            AuditEventRecord.builder()
                .eventType(AuditEventType.INSTANCE_REGISTER)
                .outcome(AuditEventRecord.OUTCOME_SUCCESS)
                .operator(agentId)
                .triggerSource(TriggerSource.API)
                .category(spec.category())
                .resourceName(spec.name())
                .detailJson(registerDetailJson(spec, weight))
                .build());
      } else if (instanceService.retireUnreportedInstance(step.category(), step.name(), agentId)) {
        removedCount++;
      }
    }
    log.info(
        "[agent-registry] register done (full replacement), agentId={}, instances={}, removed={}",
        agentId,
        instances.size(),
        removedCount);
    auditRecoveryIfNeeded(agentId, recoveredFromDown);
  }

  private void auditInstanceOwnershipConflict(
      String agentId,
      List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances,
      ConflictException conflict) {
    if (!SlotErrorCode.INSTANCE_AGENT_MISMATCH.equals(conflict.getErrorCode())) {
      return;
    }

    Optional<InstanceEntity> clash =
        instances.stream()
            .map(spec -> instanceService.findInstance(spec.category(), spec.name()).orElse(null))
            .filter(row -> row != null && !agentId.equals(row.getAgentId()))
            .findFirst();
    if (clash.isEmpty()) {

      log.warn(
          "[agent-registry] ownership-conflict instance not locatable for audit (row deleted"
              + " concurrently between rollback and lookup), agentId={}, conflict={}",
          agentId,
          conflict.getMessage());
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.INSTANCE_REGISTER)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .operator(agentId)
              .triggerSource(TriggerSource.API)
              .failureReason(conflict.getMessage())
              .detailJson(
                  KailashMetaJson.mapper()
                      .writeValueAsString(
                          Map.of(
                              "conflict",
                              conflict.getMessage(),
                              "requestedAgentId",
                              agentId,
                              "reason",
                              "clash instance row not locatable after rollback")))
              .build());
      return;
    }
    InstanceEntity row = clash.get();
    log.warn(
        "[agent-registry] register rejected by instance ownership conflict, instance={}/{},"
            + " existingAgentId={}, requestedAgentId={}",
        row.getCategory(),
        row.getName(),
        row.getAgentId(),
        agentId);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.INSTANCE_REGISTER)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .operator(agentId)
            .triggerSource(TriggerSource.API)
            .category(row.getCategory())
            .resourceName(row.getName())
            .failureReason("instance owned by agent " + row.getAgentId())
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        Map.of(
                            "category",
                            row.getCategory(),
                            "name",
                            row.getName(),
                            "existingAgentId",
                            row.getAgentId(),
                            "requestedAgentId",
                            agentId)))
            .build());
  }

  private record RegisterStep(
      String name, String category, AgentMessages.RegisterRequest.AgentInstanceSpec spec) {}

  private record HeartbeatWrite(
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health, InstanceEntity instance) {}

  private void auditRecoveryIfNeeded(String agentId, List<String> recoveredFromDown) {
    if (recoveredFromDown.isEmpty()) {
      return;
    }
    List<String> recovered = recoveredFromDown.stream().sorted().toList();
    log.info(
        "[agent-health] agent recovered by register, agentId={}, instancesMarkedUp={}",
        agentId,
        recovered);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_UP)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(agentId)
            .triggerSource(TriggerSource.API)
            .resourceName(agentId)
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(Map.of("agentId", agentId, "instancesMarkedUp", recovered)))
            .build());
  }

  public void heartbeat(AuthContext.CurrentUser principal, AgentMessages.HeartbeatRequest request) {
    Authz.requireAgentOrRoot(principal, "agent heartbeat");
    self.getObject().heartbeatInTransaction(principal.username(), request.instances());
  }

  public void heartbeatEmbedded(AgentMessages.HeartbeatRequest request) {
    self.getObject()
        .heartbeatInTransaction(embeddedProperties.getEmbeddedId(), request.instances());
  }

  @Transactional
  public void heartbeatInTransaction(
      String agentId, List<AgentMessages.HeartbeatRequest.AgentInstanceHealth> instances) {

    List<InstanceEntity> owned = new ArrayList<>(instances.size());
    for (AgentMessages.HeartbeatRequest.AgentInstanceHealth health : instances) {
      InstanceEntity instance =
          instanceService
              .findInstance(health.category(), health.name())
              .orElseThrow(
                  () ->
                      new BadRequestException(
                          KailashErrorCode.INVALID_ARGUMENT,
                          "unknown instance in heartbeat: "
                              + health.category()
                              + "/"
                              + health.name()
                              + ", register it first"));
      if (!agentId.equals(instance.getAgentId())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "instance "
                + health.category()
                + "/"
                + health.name()
                + " does not belong to agent "
                + agentId);
      }
      owned.add(instance);
    }

    List<HeartbeatWrite> writes = new ArrayList<>(instances.size());
    for (int i = 0; i < instances.size(); i++) {
      writes.add(new HeartbeatWrite(instances.get(i), owned.get(i)));
    }
    writes.sort(
        Comparator.comparing((HeartbeatWrite w) -> w.instance().getName())
            .thenComparing(w -> w.instance().getCategory()));

    Instant now = Instant.now();
    agentRegistryService.touchHeartbeat(agentId, now);
    int threshold = properties.getHeartbeatUnhealthyStrikes();
    for (HeartbeatWrite write : writes) {
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health = write.health();
      InstanceEntity instance = write.instance();
      InstanceService.HealthVerdict verdict =
          InstanceService.resolveHeartbeatHealth(
              instance.isHealthy(), instance.getProbeFailures(), health.healthy(), threshold);

      int applied =
          verdict.healthy()
              ? instanceService.updateAgentInstanceHealthRecovered(
                  health.category(),
                  health.name(),
                  agentId,
                  now,
                  heartbeatDetail(health),
                  verdict.probeFailures(),
                  instance.isHealthy(),
                  instance.getProbeFailures())
              : instanceService.updateAgentInstanceHealthGuarded(
                  health.category(),
                  health.name(),
                  agentId,
                  now,
                  heartbeatDetail(health),
                  verdict.probeFailures(),
                  instance.isHealthy(),
                  instance.getProbeFailures());

      instanceService.updateAgentInstanceGauges(
          health.category(), health.name(), agentId, health.gauges());
      if (applied == 0) {

        log.warn(
            "[agent-registry] heartbeat superseded by concurrent state change (verdict dropped,"
                + " next beat re-evaluates), instance={}/{}, agentId={},"
                + " readState=(healthy={}, probeFailures={}), reported={},"
                + " droppedVerdict=(healthy={}, probeFailures={})",
            health.category(),
            health.name(),
            agentId,
            instance.isHealthy(),
            instance.getProbeFailures(),
            health.healthy(),
            verdict.healthy(),
            verdict.probeFailures());
        continue;
      }
      instanceService.reconcileHeartbeatContexts(
          health.category(), health.name(), health.discoveredContexts());
      logHeartbeatVerdict(instance, health, verdict, threshold);
      if (verdict.healthy() != instance.isHealthy()) {
        recordInstanceHealthChange(
            instance.getCategory(),
            instance.getName(),
            agentId,
            agentId,
            instance.isHealthy(),
            verdict.probeFailures(),
            heartbeatFlipContext(health, threshold));
      }
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[agent-registry] heartbeat applied, agentId={}, instances={}, at={}",
          agentId,
          instances.size(),
          now);
    }
  }

  private void logHeartbeatVerdict(
      InstanceEntity instance,
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health,
      InstanceService.HealthVerdict verdict,
      int threshold) {
    boolean flipped = verdict.healthy() != instance.isHealthy();
    if (flipped && !verdict.healthy()) {
      log.warn(
          "[agent-registry] instance marked unhealthy by heartbeat, category={}, name={},"
              + " probeFailures={} (threshold {}), detail={}",
          instance.getCategory(),
          instance.getName(),
          verdict.probeFailures(),
          threshold,
          heartbeatDetail(health));
      return;
    }
    if (flipped) {
      log.info(
          "[agent-registry] instance marked healthy by heartbeat, category={}, name={},"
              + " probeFailures cleared (was {}), detail={}",
          instance.getCategory(),
          instance.getName(),
          instance.getProbeFailures(),
          heartbeatDetail(health));
      return;
    }
    if (!health.healthy() && instance.isHealthy()) {
      log.info(
          "[agent-registry] probe strike {}/{} (still in placement), instance={}/{}, detail={}",
          verdict.probeFailures(),
          threshold,
          instance.getCategory(),
          instance.getName(),
          heartbeatDetail(health));
    }
  }

  public void sweepLongDownAlerts(Set<String> connectedAgentIds) {
    Instant now = Instant.now();
    for (AgentEntity agent : agentRegistryService.listAgents()) {
      if (!connectedAgentIds.contains(agent.getAgentId())) {
        self.getObject().alertLongDownAgent(agent.getAgentId(), now);
      }
    }
  }

  public boolean isAgentIdentityValid(AuthContext.CurrentUser principal) {
    return userManagementService
        .findAccount(principal.username())
        .map(account -> account.getRole() == UserRole.AGENT || account.getRole() == UserRole.ROOT)
        .orElse(false);
  }

  @Transactional
  public void alertLongDownAgent(String agentId, Instant now) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null) {
      return;
    }
    Duration down = Duration.between(agent.getLastHeartbeatAt(), now);
    if (down.compareTo(properties.getDownAlertThreshold()) < 0
        || agentRegistryService.hasDownAlertSince(agentId, agent.getLastHeartbeatAt())) {
      return;
    }
    log.error(
        "[agent-health] agent still DOWN past alert threshold, agentId={}, down={},"
            + " threshold={}",
        agentId,
        down,
        properties.getDownAlertThreshold());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_DOWN_ALERT)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .operator("system")
            .triggerSource(TriggerSource.SWEEPER)
            .resourceName(agentId)
            .failureReason("agent down longer than alert threshold")
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        Map.of(
                            "agentId", agentId,
                            "down", down.toString(),
                            "downAlertThreshold", properties.getDownAlertThreshold().toString(),
                            "lastHeartbeatAt", agent.getLastHeartbeatAt().toString())))
            .build());
  }

  @Transactional
  public void applyAgentDown(String agentId, String reason) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null) {
      return;
    }
    applyAgentDownLocked(agent, agentId, reason);
  }

  @Transactional
  public void applyAgentDownIfStillDisconnected(
      String agentId, String reason, BooleanSupplier stillDisconnected) {

    Optional<AgentEntity> locked = agentRegistryService.findAgentForUpdate(agentId);
    if (locked.isEmpty() || !stillDisconnected.getAsBoolean()) {
      return;
    }
    applyAgentDownLocked(locked.get(), agentId, reason);
  }

  private void applyAgentDownLocked(AgentEntity agent, String agentId, String reason) {
    Instant now = Instant.now();
    List<String> markedDown = new ArrayList<>();
    String staleDetail =
        InstanceService.STALE_DETAIL_PREFIX
            + " since "
            + agent.getLastHeartbeatAt()
            + " ("
            + reason
            + ")";
    Map<String, Object> downContext =
        downFlipContext(reason, agent.getLastHeartbeatAt(), staleDetail);

    List<InstanceEntity> instances =
        instanceService.listAgentInstances(agentId).stream()
            .sorted(
                Comparator.comparing(InstanceEntity::getName)
                    .thenComparing(InstanceEntity::getCategory))
            .toList();
    for (InstanceEntity instance : instances) {
      Optional<InstanceEntity> locked =
          instanceService.findInstanceForUpdate(instance.getCategory(), instance.getName());
      if (locked.isEmpty()) {
        continue;
      }
      InstanceEntity row = locked.get();
      if (row.getDownSince() != null) {
        continue;
      }
      if (row.isHealthy()) {
        int flippedRow =
            instanceService.markAgentInstanceDown(
                row.getCategory(), row.getName(), agentId, now, staleDetail);
        if (flippedRow > 0) {
          markedDown.add(row.getCategory() + "/" + row.getName());
          recordInstanceHealthChange(
              row.getCategory(), row.getName(), agentId, "system", true, 0, downContext);
        }
        continue;
      }
      int markedEpisode =
          instanceService.markAgentInstanceDownStaleDetail(
              row.getCategory(), row.getName(), agentId, now, staleDetail);
      if (markedEpisode > 0) {

        markedDown.add(row.getCategory() + "/" + row.getName());
      }
    }
    if (markedDown.isEmpty()) {
      return;
    }
    log.error(
        "[agent-health] agent DOWN (ws disconnected), agentId={}, reason={}, lastHeartbeatAt={},"
            + " instancesMarkedDown={}",
        agentId,
        reason,
        agent.getLastHeartbeatAt(),
        markedDown);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_DOWN)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator("system")
            .triggerSource(TriggerSource.API)
            .resourceName(agentId)
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        Map.of(
                            "agentId", agentId,
                            "reason", reason,
                            "lastHeartbeatAt", agent.getLastHeartbeatAt().toString(),
                            "instancesMarkedDown", markedDown)))
            .build());
  }

  private static String instanceKey(String category, String name) {
    return category + "/" + name;
  }

  private static PlacementDeclaration resolvePlacementDeclaration(
      List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances) {
    String site = instances.get(0).site();
    Double weight = instances.get(0).weight();
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : instances) {
      if (!Objects.equals(site, spec.site())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "all instances of one register must declare the same site: "
                + site
                + " vs "
                + spec.site());
      }
      if (!Objects.equals(weight, spec.weight())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "all instances of one register must declare the same weight: "
                + weight
                + " vs "
                + spec.weight());
      }
    }
    if (weight != null && (weight <= 0 || weight > 100)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "weight must be in (0, 100], got: " + weight);
    }
    return new PlacementDeclaration(site, weight == null ? AgentEntity.DEFAULT_WEIGHT : weight);
  }

  private AccountOwnership resolveOwnership(AuthContext.CurrentUser principal) {
    if (principal.role() == UserRole.ROOT) {
      return new AccountOwnership(AgentEntity.POOL_TENANT, null);
    }
    UserEntity account = userManagementService.requireByUsername(principal.username());
    String pool = account.getAgentPool();
    if (pool == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "agent account "
              + account.getUsername()
              + " carries no agent pool (platform infrastructure account), instance registration"
              + " not supported");
    }
    if (AgentEntity.POOL_TENANT.equals(pool)) {
      if (account.getTenantId() == null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "tenant pool agent account " + account.getUsername() + " carries no tenant");
      }
      return new AccountOwnership(pool, account.getTenantId());
    }
    return new AccountOwnership(pool, null);
  }

  private static void requireSiteMatrix(AccountOwnership ownership, String site) {
    if (ownership.tenantId() == null) {
      if (site != null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "site must not be declared on register for platform-level agents (PROVIDER pool or"
                + " platform account)");
      }
      return;
    }
    if (site == null || site.isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "site is required for TENANT pool agent register (isolation key (tenantId, site))");
    }
  }

  private record PlacementDeclaration(String site, double weight) {}

  private record AccountOwnership(String pool, String tenantId) {}

  private static String heartbeatDetail(AgentMessages.HeartbeatRequest.AgentInstanceHealth health) {
    if (health.detail() != null && !health.detail().isBlank()) {
      String prefixed = "agent report: " + health.detail();
      return prefixed.length() <= PROBE_DETAIL_MAX_LENGTH
          ? prefixed
          : prefixed.substring(0, PROBE_DETAIL_MAX_LENGTH - 3) + "...";
    }
    return "agent report: healthy="
        + health.healthy()
        + (health.discoveredContexts() == null
            ? ""
            : ", contexts=" + health.discoveredContexts().size());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String registerDetailJson(
      AgentMessages.RegisterRequest.AgentInstanceSpec spec, double weight) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(spec.name(), ""));
    detail.put("endpoint", Objects.requireNonNullElse(spec.endpoint(), ""));
    detail.put("version", Objects.requireNonNullElse(spec.version(), ""));
    detail.put("capacity", spec.capacity());
    detail.put("site", Objects.requireNonNullElse(spec.site(), ""));
    detail.put("weight", weight);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private void recordInstanceHealthChange(
      String category,
      String instanceName,
      String agentId,
      String operator,
      boolean wasHealthy,
      int probeFailures,
      Map<String, Object> legContext) {
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.INSTANCE_HEALTH_CHANGE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(operator)
            .triggerSource(TriggerSource.API)
            .category(category)
            .resourceName(instanceName)
            .detailJson(
                healthChangeDetailJson(
                    instanceName, agentId, wasHealthy, probeFailures, legContext))
            .build());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String healthChangeDetailJson(
      String name,
      String agentId,
      boolean wasHealthy,
      int probeFailures,
      Map<String, Object> legContext) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", name);
    detail.put("agentId", agentId);
    detail.put("healthy", !wasHealthy);
    detail.put("wasHealthy", wasHealthy);
    detail.put("probeFailures", probeFailures);
    detail.putAll(legContext);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Object> heartbeatFlipContext(
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health, int threshold) {
    Map<String, Object> context = new LinkedHashMap<>();
    context.put("threshold", threshold);
    context.put("detail", heartbeatDetail(health));
    return context;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Object> downFlipContext(
      String reason, Instant lastHeartbeatAt, String staleDetail) {
    Map<String, Object> context = new LinkedHashMap<>();
    context.put("reason", reason);
    context.put("lastHeartbeatAt", lastHeartbeatAt.toString());
    context.put("detail", staleDetail);
    return context;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Object> registerFlipContext(String previousAgentId) {
    Map<String, Object> context = new LinkedHashMap<>();
    if (previousAgentId != null) {
      context.put("previousAgentId", previousAgentId);
    }
    context.put("detail", "agent register: instance re-declared, unhealthy state reset");
    return context;
  }
}
