/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementDecision;
import com.wxcount.kailash.engine.placement.service.PlacementEngine;
import com.wxcount.kailash.engine.placement.service.PlacementFailure;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.PlacementInputs;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import com.wxcount.kailash.sdk.spi.EndpointShapeValidator;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class InstanceService {

  private static final String POSTGRESQL_CATEGORY = "postgresql";

  public static final String STALE_DETAIL_PREFIX = "agent down";

  private final InstanceRepository instanceRepository;
  private final SpecModuleRegistry specModules;
  private final SlotRepository slotRepository;
  private final PgPoolResourceRepository pgPoolResourceRepository;
  private final CredentialGroupRepository groupRepository;
  private final CategoryEnablement enablement;
  private final PlacementInputs placementInputs;
  private final TenantRegistryService tenantRegistry;

  public InstanceService(
      InstanceRepository instanceRepository,
      SpecModuleRegistry specModules,
      SlotRepository slotRepository,
      PgPoolResourceRepository pgPoolResourceRepository,
      CredentialGroupRepository groupRepository,
      CategoryEnablement enablement,
      PlacementInputs placementInputs,
      TenantRegistryService tenantRegistry) {
    this.instanceRepository = instanceRepository;
    this.specModules = specModules;
    this.slotRepository = slotRepository;
    this.pgPoolResourceRepository = pgPoolResourceRepository;
    this.groupRepository = groupRepository;
    this.enablement = enablement;
    this.placementInputs = placementInputs;
    this.tenantRegistry = tenantRegistry;
  }

  public void validateAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions) {
    validateAgentInstance(
        category,
        name,
        version,
        endpoint,
        managementUrl,
        capacity,
        supportedVersions,
        null,
        null,
        null,
        null,
        false);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public void validateAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions,
      List<String> capabilities,
      com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
              .PoolDeclaration
          pool,
      String poolEndpoint,
      Integer pgPoolSize,
      boolean emptyPoolEnabled) {
    validateAgentInstance(
        category,
        name,
        version,
        endpoint,
        managementUrl,
        capacity,
        supportedVersions,
        capabilities,
        pool,
        poolEndpoint,
        pgPoolSize,
        null,
        emptyPoolEnabled);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public void validateAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions,
      List<String> capabilities,
      com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
              .PoolDeclaration
          pool,
      String poolEndpoint,
      Integer pgPoolSize,
      Integer pgWorkerPoolSize,
      boolean emptyPoolEnabled) {
    requireKnownCategory(category);
    requireSupportedVersion(category, version, supportedVersions);
    requireCapacityAtLeastOne(category, capacity);
    EndpointGuard.check(endpoint);
    requireEndpointShapeIfDeclared(category, name, endpoint);
    checkManagementUrlIfPresent(managementUrl);
    validateCapabilities(capabilities);
    validatePoolMetadata(
        name, capabilities, pool, poolEndpoint, pgPoolSize, pgWorkerPoolSize, emptyPoolEnabled);
  }

  private static void validateCapabilities(List<String> capabilities) {
    if (capabilities == null) {
      return;
    }
    Set<String> unique = new HashSet<>();
    for (String capability : capabilities) {
      if (!"EMPTY_POOL".equals(capability) && !"INITIALIZED_POOL".equals(capability)) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "unknown driver capability: " + capability);
      }
      if (!unique.add(capability)) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "duplicate driver capability: " + capability);
      }
    }
  }

  private static void validatePoolMetadata(
      String name,
      List<String> capabilities,
      com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
              .PoolDeclaration
          pool,
      String poolEndpoint,
      Integer pgPoolSize,
      Integer pgWorkerPoolSize,
      boolean emptyPoolEnabled) {
    boolean emptyPool =
        emptyPoolEnabled && capabilities != null && capabilities.contains("EMPTY_POOL");
    if (emptyPool) {
      if (pool == null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "instance " + name + " declares EMPTY_POOL but has no pool declaration");
      }
      requirePoolEndpoint(poolEndpoint, name);
      validatePoolDeclaration(pool, null);
    } else if (pool != null) {
      validatePoolDeclaration(pool, null);
    }
    if (pgPoolSize != null && pgPoolSize < 1) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "pgPoolSize must be positive, got: " + pgPoolSize);
    }
    if (pgWorkerPoolSize != null && pgWorkerPoolSize < 1) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "pgWorkerPoolSize must be positive, got: " + pgWorkerPoolSize);
    }
  }

  private static void requirePoolEndpoint(String poolEndpoint, String name) {
    if (poolEndpoint == null || poolEndpoint.isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "instance " + name + " declares EMPTY_POOL but has no poolEndpoint");
    }
    EndpointGuard.check(poolEndpoint);
  }

  public static void validatePoolDeclaration(
      com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
              .PoolDeclaration
          pool,
      Integer driverMaxCapacity) {
    if (pool.capacity() == null || pool.capacity() < 1) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "pool.capacity must be positive");
    }
    if (driverMaxCapacity != null && pool.capacity() > driverMaxCapacity) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "pool.capacity must be <= driver.maxCapacity()");
    }
    if (pool.warmup() == null || pool.warmup().isEmpty()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "pool.warmup must not be empty");
    }
    Set<String> groups = new HashSet<>();
    long total = 0;
    for (com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec
            .WarmupGroup
        group : pool.warmup()) {
      if (group == null || group.count() == null || group.count() <= 0) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "pool.warmup count must be positive");
      }
      String suffix = group.schemaSuffix();
      if (suffix == null || !suffix.matches("^[a-zA-Z_][a-zA-Z0-9_]*$") || suffix.length() > 51) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "pool.warmup schemaSuffix must match ^[a-zA-Z_][a-zA-Z0-9_]*$ and be <= 51 chars");
      }
      String key = suffix + '\0' + Boolean.TRUE.equals(group.createSchemaPrivilege());
      if (!groups.add(key)) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "duplicate pool.warmup group: " + suffix);
      }
      total += group.count();
      if (total > pool.capacity()) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "pool.warmup count sum must be <= pool.capacity");
      }
    }
  }

  private void requireKnownCategory(String category) {
    if (specModules.byCategory(category).isEmpty()) {
      throw new NotFoundException(SlotErrorCode.CATEGORY_NOT_FOUND);
    }
  }

  private static void requireSupportedVersion(
      String category, String version, List<String> supportedVersions) {
    List<String> supported = supportedVersions == null ? List.of() : supportedVersions;
    if (supported.isEmpty()) {
      if (version != null) {
        throw new BadRequestException(
            SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED,
            "category "
                + category
                + " has no version concept, version must be null, got: "
                + version);
      }
      return;
    }
    if (version == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "category "
              + category
              + " requires concrete instance version (supported: "
              + supported
              + ")");
    }
    if (!VersionMatcher.matches(supported, version)) {
      throw new BadRequestException(
          SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED,
          "category " + category + " supported versions: " + supported + ", got: " + version);
    }
  }

  private static void requireCapacityAtLeastOne(String category, Integer capacity) {
    if (capacity == null || capacity < 1) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "capacity must be >= 1 for category " + category + ", got: " + capacity);
    }
  }

  public record RegisteredInstanceHealth(
      boolean wasHealthy,
      String previousAgentId,
      boolean wasDownMarked,
      boolean connectionAddressChanged,
      String previousEndpoint,
      String previousPoolEndpoint) {

    public RegisteredInstanceHealth(
        boolean wasHealthy,
        String previousAgentId,
        boolean wasDownMarked,
        boolean connectionAddressChanged) {
      this(wasHealthy, previousAgentId, wasDownMarked, connectionAddressChanged, null, null);
    }

    public RegisteredInstanceHealth(
        boolean wasHealthy, String previousAgentId, boolean wasDownMarked) {
      this(wasHealthy, previousAgentId, wasDownMarked, false, null, null);
    }
  }

  public RegisteredInstanceHealth persistAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions,
      String agentId,
      String tenantId,
      String site) {
    return persistAgentInstance(
        category,
        name,
        version,
        endpoint,
        managementUrl,
        capacity,
        supportedVersions,
        agentId,
        tenantId,
        site,
        null,
        null,
        null,
        null,
        null);
  }

  private static void requireAgentOwnership(
      InstanceEntity existing, String category, String name, String agentId) {
    if (existing != null && existing.isHealthy() && !agentId.equals(existing.getAgentId())) {
      throw new ConflictException(
          SlotErrorCode.INSTANCE_AGENT_MISMATCH,
          "instance "
              + category
              + "/"
              + name
              + " is owned by agent "
              + existing.getAgentId()
              + "; registration by agent "
              + agentId
              + " rejected (take over = remove it from the owning agent's declaration first)");
    }
  }

  private static boolean connectionAddressChanged(
      InstanceEntity existing, String endpoint, String poolEndpoint) {
    return existing != null
        && (!Objects.equals(existing.getEndpoint(), endpoint)
            || !Objects.equals(existing.getPoolEndpoint(), poolEndpoint));
  }

  private static boolean poolDeclarationChanged(
      InstanceEntity existing,
      boolean connectionAddressChanged,
      Integer poolCapacity,
      String poolWarmup) {
    return existing == null
        || connectionAddressChanged
        || !Objects.equals(existing.getPoolCapacity(), poolCapacity)
        || !Objects.equals(existing.getPoolWarmup(), poolWarmup);
  }

  private static boolean preservePrewarmCompleted(
      InstanceEntity existing, boolean poolDeclarationChanged) {
    return !poolDeclarationChanged && Boolean.TRUE.equals(existing.isPoolPrewarmCompleted());
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public RegisteredInstanceHealth persistAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions,
      String agentId,
      String tenantId,
      String site,
      List<String> capabilities,
      Integer poolCapacity,
      String poolWarmup,
      String poolEndpoint,
      Integer pgPoolSize) {
    return persistAgentInstance(
        category,
        name,
        version,
        endpoint,
        managementUrl,
        capacity,
        supportedVersions,
        agentId,
        tenantId,
        site,
        capabilities,
        poolCapacity,
        poolWarmup,
        poolEndpoint,
        pgPoolSize,
        null);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public RegisteredInstanceHealth persistAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      List<String> supportedVersions,
      String agentId,
      String tenantId,
      String site,
      List<String> capabilities,
      Integer poolCapacity,
      String poolWarmup,
      String poolEndpoint,
      Integer pgPoolSize,
      Integer pgWorkerPoolSize) {

    InstanceEntity existing =
        instanceRepository.findByCategoryAndNameForUpdate(category, name).orElse(null);
    requireAgentOwnership(existing, category, name, agentId);
    boolean wasHealthy = existing == null || existing.isHealthy();
    boolean connectionAddressChanged = connectionAddressChanged(existing, endpoint, poolEndpoint);
    String previousAgentId = existing == null ? null : existing.getAgentId();
    String previousEndpoint = existing == null ? null : existing.getEndpoint();
    String previousPoolEndpoint = existing == null ? null : existing.getPoolEndpoint();
    boolean wasDownMarked = existing != null && existing.getDownSince() != null;
    boolean poolDeclarationChanged =
        poolDeclarationChanged(existing, connectionAddressChanged, poolCapacity, poolWarmup);
    InstanceEntity entity = existing == null ? new InstanceEntity() : existing;
    entity.setCategory(category);
    entity.setName(name);
    entity.setAgentId(agentId);
    entity.setTenantId(tenantId);
    entity.setSite(site);
    entity.setVersion(version);
    entity.setEndpoint(endpoint);
    entity.setManagementUrl(managementUrl);

    entity.setAdminCredentials(null);
    entity.setAttributes(null);
    entity.setCapacity(capacity);
    entity.setSupportedVersions(supportedVersions);
    entity.setCapabilities(capabilities);
    entity.setPoolCapacity(poolCapacity);
    entity.setPoolWarmup(poolWarmup);
    entity.setPoolEndpoint(poolEndpoint);
    entity.setPgPoolSize(pgPoolSize);
    entity.setPgWorkerPoolSize(pgWorkerPoolSize);
    entity.setPoolPrewarmCompleted(preservePrewarmCompleted(existing, poolDeclarationChanged));
    entity.setHealthy(true);
    entity.setProbeFailures(0);

    entity.setDownSince(null);
    entity.setRegisteredAt(Instant.now());
    instanceRepository.save(entity);
    log.info(
        "[instance-pool] agent register category={}, name={}, version={}, endpoint={}, capacity={},"
            + " agentId={}, previousAgentId={}, wasHealthy={}, wasDownMarked={}, tenantId={},"
            + " site={}",
        category,
        name,
        version,
        endpoint,
        capacity,
        agentId,
        previousAgentId,
        wasHealthy,
        wasDownMarked,
        tenantId,
        site);
    return new RegisteredInstanceHealth(
        wasHealthy,
        previousAgentId,
        wasDownMarked,
        connectionAddressChanged,
        previousEndpoint,
        previousPoolEndpoint);
  }

  public List<InstanceEntity> listAgentInstances(String agentId) {
    return instanceRepository.findByAgentIdOrderByNameAscCategoryAsc(agentId);
  }

  public boolean retireUnreportedInstance(String category, String name, String agentId) {
    InstanceEntity locked =
        instanceRepository.findByCategoryAndNameForUpdate(category, name).orElse(null);
    if (locked == null) {
      return false;
    }
    if (!agentId.equals(locked.getAgentId())) {

      log.info(
          "[instance-pool] unreported instance re-owned by another agent before retire, skipping:"
              + " {}/{}, retiredBy={}, currentOwner={}",
          category,
          name,
          agentId,
          locked.getAgentId());
      return false;
    }
    long active = leasedCount(category, name);
    if (active > 0) {
      throw new ConflictException(
          SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
          "instance "
              + category
              + "/"
              + name
              + " owned by agent "
              + agentId
              + " has "
              + active
              + " active slots but was not declared in this register (full replacement rejected;"
              + " release the slots or keep the instance in agent.yml, then restart the agent)");
    }
    if (POSTGRESQL_CATEGORY.equals(category)
        && pgPoolResourceRepository.existsByInstanceName(name)) {
      throw new ConflictException(
          SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
          "instance "
              + category
              + "/"
              + name
              + " owned by agent "
              + agentId
              + " has pool resources but was not declared in this register (full replacement"
              + " rejected; discard the pool resources or keep the instance in agent.yml, then"
              + " restart the agent)");
    }
    instanceRepository.deleteByCategoryAndName(category, name);
    log.info(
        "[instance-pool] agent instance retired (unreported, no active slots): {}/{}, agentId={}",
        category,
        name,
        agentId);
    return true;
  }

  public int markAgentInstanceDown(
      String category, String name, String agentId, Instant at, String detail) {
    return instanceRepository.markAgentDown(category, name, agentId, at, detail);
  }

  public int markAgentInstanceDownStaleDetail(
      String category, String name, String agentId, Instant at, String detail) {
    return instanceRepository.markAgentDownStaleDetail(category, name, agentId, at, detail);
  }

  public int updateAgentInstanceHealthGuarded(
      String category,
      String name,
      String agentId,
      Instant at,
      String detail,
      int failures,
      boolean wasHealthy,
      int wasFailures) {
    return instanceRepository.updateAgentHealthGuarded(
        category, name, agentId, at, detail, failures, wasHealthy, wasFailures);
  }

  public int updateAgentInstanceHealthRecovered(
      String category,
      String name,
      String agentId,
      Instant at,
      String detail,
      int failures,
      boolean wasHealthy,
      int wasFailures) {
    return instanceRepository.updateAgentHealthRecovered(
        category, name, agentId, at, detail, failures, wasHealthy, wasFailures);
  }

  public int updateAgentInstanceGauges(
      String category, String name, String agentId, Map<String, Long> gauges) {
    return instanceRepository.updateAgentGauges(category, name, agentId, gauges);
  }

  public static HealthVerdict resolveHeartbeatHealth(
      boolean wasHealthy, int previousFailures, boolean reportedHealthy, int threshold) {
    if (reportedHealthy) {
      return new HealthVerdict(true, 0);
    }
    int failures = previousFailures + 1;

    return new HealthVerdict(wasHealthy && failures < threshold, failures);
  }

  public record HealthVerdict(boolean healthy, int probeFailures) {}

  public void reconcileHeartbeatContexts(String category, String name, Set<String> discovered) {
    if (discovered == null || discovered.isEmpty()) {
      return;
    }
    reconcileDiscoveredContexts(category, name, discovered);
  }

  private void requireEndpointShapeIfDeclared(String category, String name, String endpoint) {
    boolean requiresBareHttpEndpoint =
        specModules.byCategory(category).map(SpecModule::requiresBareHttpEndpoint).orElse(false);
    if (requiresBareHttpEndpoint) {
      EndpointShapeValidator.requireBareHttpUrl(endpoint, category, name);
    }
  }

  private static void checkManagementUrlIfPresent(String managementUrl) {
    if (managementUrl != null) {
      EndpointGuard.check(managementUrl);
    }
  }

  public List<InstanceDescriptor> list(String category) {
    return list(category, null);
  }

  public List<InstanceDescriptor> list(String category, String tenantFilter) {
    if (specModules.byCategory(category).isEmpty()) {
      throw new NotFoundException(
          SlotErrorCode.CATEGORY_NOT_FOUND, "category " + category + " not found");
    }
    List<InstanceEntity> rows =
        tenantFilter == null
            ? instanceRepository.findByCategory(category)
            : instanceRepository.findByCategoryAndTenantId(category, tenantFilter);
    return rows.stream().map(this::toDescriptor).toList();
  }

  public Optional<List<String>> supportedVersionsOf(String category) {
    List<InstanceEntity> rows = instanceRepository.findByCategory(category);
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Set<String> merged = new LinkedHashSet<>();
    for (InstanceEntity row : rows) {
      if (row.getSupportedVersions() != null) {
        merged.addAll(row.getSupportedVersions());
      }
    }
    return Optional.of(List.copyOf(merged));
  }

  private InstanceDescriptor toDescriptor(InstanceEntity entity) {
    return new InstanceDescriptor(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        entity.isHealthy(),
        leasedCount(entity.getCategory(), entity.getName()),
        entity.getCapacity(),
        entity.getAgentId(),
        entity.getTenantId(),
        entity.getSite(),
        entity.getLastProbeAt(),
        entity.getLastProbeDetail(),
        entity.getGauges());
  }

  public Optional<InstanceEntity> findInstance(String category, String name) {
    return instanceRepository.findByCategoryAndName(category, name);
  }

  public List<InstanceEntity> findInstances(String category) {
    return instanceRepository.findByCategory(category);
  }

  public InstanceEntity save(InstanceEntity entity) {
    return instanceRepository.save(entity);
  }

  public Optional<InstanceEntity> findInstanceForUpdate(String category, String name) {
    return instanceRepository.findByCategoryAndNameForUpdate(category, name);
  }

  public record InstanceOrigin(String agentId) {

    public boolean isAgent() {
      return agentId != null && !agentId.isBlank();
    }
  }

  public Optional<InstanceOrigin> findOrigin(String category, String name) {
    if (name == null) {
      return Optional.empty();
    }
    return instanceRepository
        .findByCategoryAndName(category, name)
        .map(row -> new InstanceOrigin(row.getAgentId()));
  }

  public PlacedInstance selectAndLock(
      String category,
      String requestedVersion,
      String groupUsername,
      SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity) {
    String pinnedInstance = pinnedInstanceOf(snapshotAffinity);

    List<InstanceEntity> allInstances = instanceRepository.findByCategory(category);
    List<InstanceEntity> candidates = allInstances;
    candidates = narrowToSnapshotPinned(candidates, pinnedInstance, category);
    candidates = narrowToSnapshotAgent(candidates, snapshotAffinity, category);
    Set<String> groupBound = groupBoundOf(category, groupUsername, identity, allInstances);
    PlacementDecision decision =
        PlacementEngine.select(
            placementInputs.build(identity, category, requestedVersion, groupBound, candidates));
    if (decision.failed()) {
      logRejection(decision.rejection(), category, requestedVersion, pinnedInstance, candidates);
      throw rejectionOf(decision.rejection(), category, requestedVersion, pinnedInstance);
    }
    List<InstanceEntity> ranked = decision.rankedTargets();

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<String, Integer> rankOf = new HashMap<>();
    for (int i = 0; i < ranked.size(); i++) {
      rankOf.put(ranked.get(i).getName(), i);
    }

    List<InstanceEntity> lockOrder =
        ranked.stream().sorted(Comparator.comparing(InstanceEntity::getName)).toList();
    ChosenRank chosen = null;

    List<String> rejectedInLock = new ArrayList<>();
    for (InstanceEntity candidate : lockOrder) {

      InstanceEntity locked =
          instanceRepository
              .findByCategoryAndNameForUpdate(category, candidate.getName())
              .orElseThrow(
                  () ->
                      new ServiceUnavailableException(
                          SlotErrorCode.NO_AVAILABLE_INSTANCE,
                          "instance "
                              + category
                              + "/"
                              + candidate.getName()
                              + " disappeared during placement (re-register and retry)"));

      if (!enablement.isEnabled(category)) {
        throw new BadRequestException(
            SlotErrorCode.CATEGORY_DISABLED,
            "category "
                + category
                + " is disabled (kailash.plugin."
                + category
                + ".enabled=false or disabled at runtime)");
      }
      if (!locked.isHealthy()) {

        requirePinnedHealthy(locked, pinnedInstance, category);
        if (log.isDebugEnabled()) {
          log.debug(
              "[slot-placement] candidate {} skipped in lock re-check: unhealthy (detail={})",
              locked.getName(),
              locked.getLastProbeDetail());
        }
        rejectedInLock.add(
            locked.getName() + " (unhealthy, detail=" + locked.getLastProbeDetail() + ")");
        continue;
      }
      if (requestedVersion != null
          && !VersionMatcher.matches(List.of(requestedVersion), locked.getVersion())) {
        if (log.isDebugEnabled()) {
          log.debug(
              "[slot-placement] candidate {} skipped in lock re-check: version {} does not match"
                  + " requested {}",
              locked.getName(),
              locked.getVersion(),
              requestedVersion);
        }
        rejectedInLock.add(
            locked.getName()
                + " (version "
                + locked.getVersion()
                + " != requested "
                + requestedVersion
                + ")");
        continue;
      }

      long used = leasedCount(category, locked.getName());
      if (used >= locked.getCapacity()) {
        if (log.isDebugEnabled()) {
          log.debug(
              "[slot-placement] candidate {} skipped in lock re-check: at capacity ({}/{})",
              locked.getName(),
              used,
              locked.getCapacity());
        }
        rejectedInLock.add(
            locked.getName() + " (at capacity " + used + "/" + locked.getCapacity() + ")");
        continue;
      }
      int rank = rankOf.get(locked.getName());
      if (chosen == null || rank < chosen.rank()) {
        chosen = new ChosenRank(rank, locked);
        if (rank == 0) {
          break;
        }
      }
    }
    if (chosen == null) {

      log.warn(
          "[slot-placement] acquire rejected, category={}, reason={}, requestedVersion={},"
              + " pinned={}, candidates=[{}]",
          category,
          SlotErrorCode.NO_CAPACITY,
          requestedVersion,
          pinnedInstance,
          String.join(", ", rejectedInLock));
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY,
          "all capacity of category "
              + category
              + " is in use"
              + (pinnedInstance == null
                  ? ""
                  : " (snapshot-pinned instance " + pinnedInstance + " full)")
              + " (release a slot or register a new instance, or wait with whenFull=WAIT)");
    }

    reverifyQuotaIfProviderLeg(decision, identity, category, requestedVersion, pinnedInstance);
    boolean affinityHit =
        decision.affinityTarget() != null
            && decision.affinityTarget().equals(chosen.entity().getName());
    return new PlacedInstance(
        chosen.entity(),
        slotRepository.findResourceNames(category, chosen.entity().getName()),
        decision.providerFallback(),
        affinityHit);
  }

  public PoolPlacement rankPoolCandidates(
      String category,
      String requestedVersion,
      PlacementIdentity identity,
      List<InstanceEntity> candidates) {
    PlacementDecision decision =
        PlacementEngine.select(
            placementInputs.build(identity, category, requestedVersion, Set.of(), candidates));
    if (decision.failed()) {
      throw rejectionOf(decision.rejection(), category, requestedVersion, null);
    }
    return new PoolPlacement(decision.rankedTargets(), decision.providerFallback());
  }

  public record PoolPlacement(List<InstanceEntity> rankedTargets, boolean providerFallback) {}

  public boolean isCategoryEnabled(String category) {
    return enablement.isEnabled(category);
  }

  public boolean hasCapacityForOneLocked(String category, String instanceName) {
    InstanceEntity locked =
        instanceRepository
            .findByCategoryAndNameForUpdate(category, instanceName)
            .orElseThrow(
                () ->
                    new ServiceUnavailableException(
                        SlotErrorCode.NO_AVAILABLE_INSTANCE,
                        "instance "
                            + category
                            + "/"
                            + instanceName
                            + " disappeared during pool placement (re-register and retry)"));
    return leasedCount(category, locked.getName()) < locked.getCapacity();
  }

  private void reverifyQuotaIfProviderLeg(
      PlacementDecision decision,
      PlacementIdentity identity,
      String category,
      String requestedVersion,
      String pinnedInstance) {
    if (decision.providerFallback()) {
      reverifyProviderQuotaUnderLock(
          identity.tenantId(), category, requestedVersion, pinnedInstance);
    }
  }

  public void reverifyProviderQuotaUnderLock(
      String tenantId, String category, String requestedVersion, String pinnedInstance) {
    TenantEntity lockedTenant =
        tenantRegistry
            .findForUpdate(tenantId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "tenant row "
                            + tenantId
                            + " disappeared during provider-quota recheck"
                            + " (ka_tenant has no delete API - manual DB deletion"
                            + " mid-placement?)"));
    Integer quota = lockedTenant.getProviderSlotQuota();
    if (quota == null) {
      return;
    }
    long active = slotRepository.countByTenantIdAndProvider(tenantId, true);
    if (active >= quota) {
      log.warn(
          "[slot-placement] acquire rejected in-lock, category={}, requestedVersion={}, pinned={},"
              + " reason=PROVIDER_QUOTA_EXHAUSTED, tenant={}, quota={}, active={}",
          category,
          requestedVersion,
          pinnedInstance,
          tenantId,
          quota,
          active);
      throw new ConflictException(
          SlotErrorCode.SLOT_PLACEMENT_CONFLICT,
          PlacementEngine.quotaExhaustedMessage(tenantId, quota, active));
    }
  }

  private Set<String> groupBoundOf(
      String category,
      String groupUsername,
      PlacementIdentity identity,
      List<InstanceEntity> allInstances) {
    if (groupUsername == null) {
      return Set.of();
    }
    String tenantScope = identity.platform() ? null : identity.tenantId();
    Set<String> pinned =
        groupRepository.findInstanceNamesByCategoryAndTenantIdAndUsername(
            category, tenantScope, groupUsername);
    if (pinned.isEmpty() || identity.platform()) {
      return pinned;
    }
    Set<String> providerMembers = placementInputs.providerPoolMemberNames(allInstances);
    Set<String> narrowed = new LinkedHashSet<>();
    for (String name : pinned) {
      InstanceEntity instance = findByName(allInstances, name);
      if (instance == null
          || identity.tenantId().equals(instance.getTenantId())
          || providerMembers.contains(name)) {
        narrowed.add(name);
      }
    }
    return narrowed;
  }

  private static InstanceEntity findByName(List<InstanceEntity> instances, String name) {
    for (InstanceEntity instance : instances) {
      if (instance.getName().equals(name)) {
        return instance;
      }
    }
    return null;
  }

  private long leasedCount(String category, String instanceName) {
    long leased = slotRepository.countByInstanceNameAndPoolResourceIdIsNull(category, instanceName);
    if (!POSTGRESQL_CATEGORY.equals(category)) {
      return leased;
    }
    return leased + pgPoolResourceRepository.countLeasedByInstanceName(instanceName);
  }

  private void logRejection(
      PlacementDecision.Rejection rejection,
      String category,
      String requestedVersion,
      String pinnedInstance,
      List<InstanceEntity> candidates) {
    if (rejection.reason() == PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED
        || rejection.reason() == PlacementFailure.GROUP_BOUND_UNAVAILABLE
        || rejection.reason() == PlacementFailure.PROVIDER_QUOTA_EXHAUSTED) {
      log.warn(
          "[slot-placement] acquire rejected, category={}, reason={}, requestedVersion={},"
              + " pinned={}, detail={}",
          category,
          rejection.reason(),
          requestedVersion,
          pinnedInstance,
          rejection.message());
      return;
    }
    log.warn(
        "[slot-placement] acquire rejected, category={}, reason={}, requestedVersion={}, pinned={},"
            + " candidates=[{}]",
        category,
        rejection.reason(),
        requestedVersion,
        pinnedInstance,
        candidateSnapshot(category, candidates));
  }

  private String candidateSnapshot(String category, List<InstanceEntity> candidates) {
    return candidates.stream()
        .map(
            instance ->
                instance.getName()
                    + "(healthy="
                    + instance.isHealthy()
                    + ", version="
                    + instance.getVersion()
                    + ", used="
                    + leasedCount(category, instance.getName())
                    + "/"
                    + instance.getCapacity()
                    + ", site="
                    + instance.getSite()
                    + (instance.isHealthy()
                        ? ""
                        : ", lastProbeDetail=" + instance.getLastProbeDetail())
                    + ")")
        .collect(Collectors.joining(", "));
  }

  private static RuntimeException rejectionOf(
      PlacementDecision.Rejection rejection,
      String category,
      String requestedVersion,
      String pinnedInstance) {
    return switch (rejection.reason()) {
      case NO_HEALTHY ->
          new ServiceUnavailableException(
              SlotErrorCode.NO_AVAILABLE_INSTANCE,
              "no healthy instance for category "
                  + category
                  + (requestedVersion == null ? "" : " version " + requestedVersion)
                  + " (see registered instances at GET /api/categories/"
                  + category
                  + "/instances)");
      case ALL_AT_CAPACITY ->
          new ServiceUnavailableException(
              SlotErrorCode.NO_CAPACITY,
              "all capacity of category "
                  + category
                  + " is in use"
                  + (pinnedInstance == null
                      ? ""
                      : " (snapshot-pinned instance " + pinnedInstance + " full)")
                  + " (release a slot or register a new instance, or wait with whenFull=WAIT)");
      case SITES_EXHAUSTED_FALLBACK_DISABLED, GROUP_BOUND_UNAVAILABLE, PROVIDER_QUOTA_EXHAUSTED ->
          new ConflictException(SlotErrorCode.SLOT_PLACEMENT_CONFLICT, rejection.message());
    };
  }

  private record ChosenRank(int rank, InstanceEntity entity) {}

  public record SnapshotAffinity(String sourceInstanceName, String agentId) {}

  private static String pinnedInstanceOf(SnapshotAffinity affinity) {
    return affinity == null ? null : affinity.sourceInstanceName();
  }

  private static List<InstanceEntity> narrowToSnapshotAgent(
      List<InstanceEntity> candidates, SnapshotAffinity affinity, String category) {
    if (affinity == null) {
      return candidates;
    }
    String agentId = affinity.agentId();
    List<InstanceEntity> narrowed =
        candidates.stream().filter(i -> Objects.equals(i.getAgentId(), agentId)).toList();
    if (narrowed.isEmpty()) {
      throw new ConflictException(
          SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE,
          "snapshot was taken on "
              + (agentId == null ? "a control-plane (LOCAL) instance" : "agent " + agentId)
              + " but category "
              + category
              + " has no eligible instance of that ownership (snapshot-affinity placement"
              + " refuses other agents; register an instance owned by the snapshot's agent)");
    }
    return narrowed;
  }

  private List<InstanceEntity> narrowToSnapshotPinned(
      List<InstanceEntity> candidates, String pinnedInstance, String category) {
    if (pinnedInstance == null) {
      return candidates;
    }
    List<InstanceEntity> narrowed =
        candidates.stream().filter(i -> pinnedInstance.equals(i.getName())).toList();
    if (narrowed.isEmpty()) {
      throw new NotFoundException(
          SlotErrorCode.INSTANCE_NOT_FOUND,
          "snapshot was taken on instance "
              + pinnedInstance
              + " which is not registered for category "
              + category
              + " (template distribution refuses to place elsewhere; register the instance or"
              + " re-snapshot)");
    }
    requirePinnedHealthy(narrowed.get(0), pinnedInstance, category);
    return narrowed;
  }

  private void requirePinnedHealthy(
      InstanceEntity instance, String pinnedInstance, String category) {
    if (pinnedInstance != null && !instance.isHealthy()) {
      throw new BadRequestException(
          SlotErrorCode.INSTANCE_UNREACHABLE,
          "snapshot was taken on instance "
              + pinnedInstance
              + " which is currently unhealthy for category "
              + category
              + " (template distribution refuses to place elsewhere; wait for the instance to"
              + " recover or re-snapshot)");
    }
  }

  public Optional<InstanceEntity> lockInstance(String category, String name) {
    return instanceRepository.findByCategoryAndNameForUpdate(category, name);
  }

  public List<InstanceEntity> lockAllForCategory(String category) {
    return instanceRepository.findByCategoryForUpdate(category);
  }

  private void reconcileDiscoveredContexts(
      String category, String instanceName, Set<String> discovered) {

    if (slotRepository.existsByCategoryAndInstanceNameAndStatusIn(
        category, instanceName, EnumSet.of(SlotStatus.ALLOCATING, SlotStatus.PROVISIONING))) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[instance-pool] skip context reconciliation on {}/{}: in-flight acquire/provision"
                + " slot row detected (ALLOCATING/PROVISIONING), retry next probe cycle",
            category,
            instanceName);
      }
      return;
    }
    Set<String> ledgered = Set.copyOf(slotRepository.findResourceNames(category, instanceName));
    Set<String> orphans = new HashSet<>(discovered);
    orphans.removeAll(ledgered);
    if (!orphans.isEmpty()) {
      log.warn(
          "[instance-pool] orphan browser contexts on {}/{} outside the slot ledger (manual"
              + " disposal needed): {}",
          category,
          instanceName,
          orphans);
    }
  }
}
