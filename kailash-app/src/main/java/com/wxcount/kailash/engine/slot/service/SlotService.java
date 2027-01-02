/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.dispatch.AgentSlotDriverResolver;
import com.wxcount.kailash.engine.agent.dispatch.RemoteAgentDispatcher;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.AffinityService;
import com.wxcount.kailash.engine.placement.service.AgentPlacementMeta;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.engine.slot.repository.SqliteConstraintViolations;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupState;
import com.wxcount.kailash.sdk.slot.ReservedSlotNames;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import com.wxcount.kailash.sdk.spi.SpecModule;
import com.wxcount.kailash.sdk.validation.WeakPasswordBlacklist;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
@Slf4j

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.ExcessivePublicCount"})
public class SlotService {

  private final SpecModuleRegistry specModules;

  private static final Set<SlotStatus> RECONCILE_FAILED_ELIGIBLE =
      EnumSet.of(SlotStatus.ALLOCATED, SlotStatus.PROVISIONED);

  private static final Pattern SLOT_ID_PATTERN = Pattern.compile("^slot-[A-Za-z0-9_-]{21}$");

  private static final String EXECUTION_POOL_EMBEDDED = "EMBEDDED";

  private final SlotRepository slotRepository;
  private final SnapshotRepository snapshotRepository;
  private final ObjectProvider<SnapshotStore> snapshotStoreProvider;
  private final CategoryEnablement enablement;
  private final SlotTimeoutProperties timeoutProperties;
  private final InstanceService instanceService;
  private final Environment environment;
  private final AuditService auditService;
  private final ObjectProvider<RelayLifecycle> relayLifecycleProvider;
  private final SlotRequestAssembler assembler;
  private final SnapshotQuotaGuard snapshotQuotaGuard;
  private final AgentOperationService agentOperationService;
  private final AgentRepository agentRepository;
  private final InstanceRepository instanceRepository;
  private final CredentialGroupRepository credentialGroupRepository;
  private final AffinityService affinityService;
  private final AuditQueryService auditQueryService;
  private final SlotDriverResolver driverResolver;
  private final SeedLimitValidator seedLimitValidator;

  @Autowired private ObjectProvider<PoolPrewarmService> poolPrewarmServices;

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotService(
      SpecModuleRegistry specModules,
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      ObjectProvider<SnapshotStore> snapshotStoreProvider,
      CategoryEnablement enablement,
      SlotTimeoutProperties timeoutProperties,
      InstanceService instanceService,
      InstanceRepository instanceRepository,
      CredentialGroupRepository credentialGroupRepository,
      Environment environment,
      AuditService auditService,
      AgentOperationService agentOperationService,
      AgentRepository agentRepository,
      ObjectProvider<RelayLifecycle> relayLifecycleProvider,
      SnapshotQuotaGuard snapshotQuotaGuard,
      AffinityService affinityService,
      AuditQueryService auditQueryService,
      SlotDriverResolver driverResolver) {
    this(
        specModules,
        slotRepository,
        snapshotRepository,
        snapshotStoreProvider,
        enablement,
        timeoutProperties,
        instanceService,
        instanceRepository,
        credentialGroupRepository,
        environment,
        auditService,
        agentOperationService,
        agentRepository,
        relayLifecycleProvider,
        snapshotQuotaGuard,
        affinityService,
        auditQueryService,
        driverResolver,
        defaultSeedLimitValidator(specModules));
  }

  @Autowired
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotService(
      SpecModuleRegistry specModules,
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      ObjectProvider<SnapshotStore> snapshotStoreProvider,
      CategoryEnablement enablement,
      SlotTimeoutProperties timeoutProperties,
      InstanceService instanceService,
      InstanceRepository instanceRepository,
      CredentialGroupRepository credentialGroupRepository,
      Environment environment,
      AuditService auditService,
      AgentOperationService agentOperationService,
      AgentRepository agentRepository,
      ObjectProvider<RelayLifecycle> relayLifecycleProvider,
      SnapshotQuotaGuard snapshotQuotaGuard,
      AffinityService affinityService,
      AuditQueryService auditQueryService,
      SlotDriverResolver driverResolver,
      SeedLimitValidator seedLimitValidator) {
    this.specModules = specModules;
    this.slotRepository = slotRepository;
    this.snapshotRepository = snapshotRepository;
    this.snapshotStoreProvider = snapshotStoreProvider;
    this.enablement = enablement;
    this.timeoutProperties = timeoutProperties;
    this.instanceService = instanceService;
    this.environment = environment;
    this.auditService = auditService;
    this.agentOperationService = agentOperationService;
    this.agentRepository = agentRepository;
    this.relayLifecycleProvider = relayLifecycleProvider;
    this.snapshotQuotaGuard = snapshotQuotaGuard;
    this.affinityService = affinityService;
    this.auditQueryService = auditQueryService;
    this.instanceRepository = instanceRepository;
    this.credentialGroupRepository = credentialGroupRepository;
    this.driverResolver = driverResolver;
    this.seedLimitValidator = seedLimitValidator;
    this.assembler =
        new SlotRequestAssembler(specModules, instanceRepository, credentialGroupRepository);
  }

  private static SeedLimitValidator defaultSeedLimitValidator(SpecModuleRegistry specModules) {
    JsonMapper.Builder builder = JsonMapper.builder();
    specModules.data().forEach(module -> builder.registerSubtypes(module.slotSpecType()));
    specModules.data().stream()
        .map(SpecModule::seedSpecType)
        .filter(type -> type != null)
        .forEach(builder::registerSubtypes);
    return new SeedLimitValidator(
        new SeedLimitProperties(), builder.build(), JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
  }

  private void checkEnabled(String category) {
    if (!enablement.isEnabled(category)) {
      throw new BadRequestException(
          SlotErrorCode.CATEGORY_DISABLED,
          "category "
              + category
              + " is disabled (kailash.plugin."
              + category
              + ".enabled=false or disabled at runtime)");
    }
  }

  public SlotEntity assembleAndPersistAllocating(
      AcquireRequest request,
      String owner,
      InstanceService.SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity) {
    SlotSpec spec = validateAcquireRequest(request, snapshotAffinity);
    return assembleSlowAllocating(
        request, owner, snapshotAffinity, identity, spec, spec.category());
  }

  public SlotSpec validateAcquireRequest(
      AcquireRequest request, InstanceService.SnapshotAffinity snapshotAffinity) {
    SlotSpec spec = request.spec();
    if (spec == null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, "acquire request must contain spec");
    }
    validateIdempotencyKey(request.idempotencyKey());
    String category = spec.category();
    validateTimeout(spec);
    requireKnownCategory(category);
    validateVersion(spec, category);
    seedLimitValidator.validate(spec);
    if ("postgresql".equals(category)
        && spec.pool() != null
        && Boolean.TRUE.equals(spec.pool().empty())
        && snapshotAffinity != null) {
      throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "当前版本不支持池化快照申请");
    }
    validatePoolSelection(category, spec);
    checkTotalCapacity(category);
    checkEnabled(category);
    return spec;
  }

  private static void validatePoolSelection(String category, SlotSpec spec) {
    if (spec.pool() == null) {
      return;
    }
    if (Boolean.TRUE.equals(spec.pool().initialized())) {
      throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "当前版本不支持已初始化资源池");
    }
    if (Boolean.TRUE.equals(spec.pool().empty())) {
      if (!"postgresql".equals(category)) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID, "category " + category + " 不支持空资源池");
      }
      if (spec.requestedCredentials() != null) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID, "pool.empty=true 不支持 requestedCredentials");
      }
    }
  }

  public static boolean isPooledPgRequest(
      SlotSpec spec, InstanceService.SnapshotAffinity snapshotAffinity) {
    return "postgresql".equals(spec.category())
        && spec.requestedCredentials() == null
        && snapshotAffinity == null
        && spec.pool() != null
        && !Boolean.FALSE.equals(spec.pool().empty());
  }

  public static BadRequestException poolSpecInvalid(String detail) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "pool.empty=true 无法交付：" + detail + "；请启用相应开关或显式设置 pool.empty=false 走慢路");
  }

  public SeedPayload seedPayloadOf(SlotSpec spec) {
    return requireSpecModule(spec.category()).toSeedPayload(spec);
  }

  public ShellSpec shellSpecOf(SlotSpec spec) {
    return requireSpecModule(spec.category()).toShellSpec(spec);
  }

  public void validatePooledAgentWire(AcquireRequest request, String instanceName) {
    if (driverResolver.resolve(request.spec().category(), instanceName)
        instanceof RemoteAgentDispatcher) {
      seedLimitValidator.validateAgentWire(
          request.spec(), requireSpecModule(request.spec().category()), false);
    }
  }

  public SlotEntity assembleSlowAllocating(
      AcquireRequest request,
      String owner,
      InstanceService.SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity,
      SlotSpec spec,
      String category) {

    SlotCredentials requested = spec.requestedCredentials();
    if (requested != null && ReservedSlotNames.isReserved(requested.username())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "requestedCredentials.username is reserved (infrastructure account namespace)");
    }
    String groupUsername = requested == null ? null : requested.username();
    PlacedInstance placed =
        instanceService.selectAndLock(
            category, spec.version(), groupUsername, snapshotAffinity, identity);
    Long credentialGroupId = null;
    if (requested != null) {
      if (WeakPasswordBlacklist.isWeak(requested.password())) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "requestedCredentials.password is too common (top-100 weak-password blacklist)");
      }

      credentialGroupId =
          credentialGroupRepository
              .findByKey(
                  category, placed.entity().getName(), identity.tenantId(), requested.username())
              .orElseGet(
                  () -> {
                    CredentialGroupEntity group =
                        new CredentialGroupEntity(
                            category,
                            placed.entity().getName(),
                            identity.tenantId(),
                            requested.username(),
                            requested.password());
                    return credentialGroupRepository.saveAndFlush(group);
                  })
              .getId();
    }
    SlotEntity slot = assembleSlot(spec, placed, owner, identity, credentialGroupId);
    slot.setIdempotencyKey(request.idempotencyKey());
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setStateChangedAt(Instant.now());

    if (driverResolver.resolve(slot) instanceof RemoteAgentDispatcher) {
      seedLimitValidator.validateAgentWire(
          spec, requireSpecModule(category), snapshotAffinity != null);
    }

    try {
      slotRepository.save(slot);
    } catch (RuntimeException ex) {
      DataIntegrityViolationException normalized =
          SqliteConstraintViolations.asConstraintViolation(ex);

      if (normalized != null) {
        throw normalized;
      }
      throw ex;
    }
    if (placed.providerFallback() && !identity.platform()) {
      recordProviderFallback(slot, identity, true);
    }
    return slot;
  }

  public void recordProviderFallback(
      SlotEntity slot, PlacementIdentity identity, boolean providerFallback) {
    if (!providerFallback || identity.platform()) {
      return;
    }
    String fallbackAgentId = agentIdOf(slot);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.TENANT_FALLBACK_PROVIDER)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .slotId(slot.getSlotId())
            .category(slot.getCategory())
            .callerApp(slot.getCallerApp())
            .callerRun(slot.getCallerRun())
            .operator(operatorOf(TriggerSource.API))
            .ownerUserId(slot.getOwner())
            .tenantId(slot.getTenantId())
            .agentId(fallbackAgentId)
            .executionPool(executionPoolOf(fallbackAgentId))
            .triggerSource(TriggerSource.API)
            .resourceName(slot.getResourceName())
            .detailJson(fallbackDetailJson(identity.tenantId(), slot))
            .build());
  }

  public SlotEntity createPooledSlot(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity instance,
      PgPoolResourceEntity resource,
      AcquireResult result,
      SlotStatus status) {
    SlotSpec spec = request.spec();
    PlacedInstance placed = new PlacedInstance(instance, List.of(), false, false);
    SlotEntity slot = assembleSlot(spec, placed, owner, identity, null);
    slot.setIdempotencyKey(request.idempotencyKey());
    slot.setPoolResourceId(resource.getId());
    slot.setPoolResourceGeneration(resource.getGeneration());
    slot.setPoolPrepareEndpoint(resource.getPrepareEndpoint());
    slot.setPoolPreparePoolEndpoint(resource.getPreparePoolEndpoint());
    slot.setResourceName(result.resourceName());
    slot.setCredentials(result.credentials());
    assembler.applyConnection(slot, result);
    slot.setResourceGeneration(status == SlotStatus.ALLOCATING ? 0 : 1);
    slot.setStatus(status);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    saveSlotNormalized(slot);
    log.info(
        "[pool-acquire] slot bound, slotId={}, resourceId={}, generation={}, attempt={}, status={}",
        slot.getSlotId(),
        resource.getId(),
        resource.getGeneration(),
        resource.getCurrentAttempt(),
        status);
    return slot;
  }

  public void recordPooledAcquireSuccess(
      SlotEntity slot, long startMillis, PlacementIdentity identity) {
    if (slot.getStatus() != SlotStatus.ALLOCATED && slot.getStatus() != SlotStatus.PROVISIONED) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "pooled acquire success requires a stable slot status, slotId=" + slot.getSlotId());
    }
    recordAcquireSuccessAndAffinity(slot, startMillis, identity);
  }

  public SlotEntity createPooledPlaceholder(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity instance,
      PgPoolResourceEntity resource,
      boolean providerFallback) {
    PlacedInstance placed = new PlacedInstance(instance, List.of(), providerFallback, false);
    SlotEntity slot = assembleSlot(request.spec(), placed, owner, identity, null);
    slot.setIdempotencyKey(request.idempotencyKey());
    slot.setPoolResourceId(resource.getId());
    slot.setPoolResourceGeneration(resource.getGeneration());
    slot.setPoolPrepareEndpoint(resource.getPrepareEndpoint());
    slot.setPoolPreparePoolEndpoint(resource.getPreparePoolEndpoint());
    slot.setResourceName(resource.getNextSchemaName());
    slot.setCredentials(
        new SlotCredentials(resource.getNextRoleName(), resource.getNextPassword(), null));
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    saveSlotNormalized(slot);
    recordProviderFallback(slot, identity, providerFallback);
    log.info(
        "[pool-acquire] cold-start placeholder created, slotId={}, resourceId={}, generation={},"
            + " attempt={}",
        slot.getSlotId(),
        resource.getId(),
        resource.getGeneration(),
        resource.getCurrentAttempt());
    return slot;
  }

  public SlotEntity completeColdStartPlaceholder(
      String slotId,
      AcquireResult result,
      boolean seeded,
      long startMillis,
      PlacementIdentity identity) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    if (slot.getStatus() != SlotStatus.ALLOCATING
        || !Objects.equals(slot.getPoolResourceId(), result.poolResourceId())
        || result.poolGeneration() == null
        || result.poolGeneration() != slot.getPoolResourceGeneration() + 1) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "cold-start placeholder changed before completion, slotId=" + slotId);
    }
    slot.setPoolResourceGeneration(result.poolGeneration());
    slot.setCredentials(result.credentials());
    slot.setResourceName(result.resourceName());
    assembler.applyConnection(slot, result);
    slot.setStatus(seeded ? SlotStatus.PROVISIONED : SlotStatus.ALLOCATED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slot.setResourceGeneration(slot.getResourceGeneration() + 1);
    slotRepository.save(slot);
    recordAcquireSuccessAndAffinity(slot, startMillis, identity);
    return slot;
  }

  private void recordAcquireSuccessAndAffinity(
      SlotEntity slot, long startMillis, PlacementIdentity identity) {
    auditService.record(
        auditRecord(
                AuditEventType.ACQUIRE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .detailJson(acquireDetailJson(slot.getSpec(), slot, null))
            .build());
    if (!identity.platform() && identity.clientId() != null && slot.getInstanceName() != null) {
      affinityService.remember(
          identity.tenantId(),
          identity.clientId(),
          slot.getCategory(),
          slot.getInstanceName(),
          operatorOf(TriggerSource.API));
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public void recordPoolRelease(
      SlotEntity slot,
      String outcome,
      String reason,
      TriggerSource triggerSource,
      long startMillis,
      long attempt) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("resourceId", slot.getPoolResourceId());
    detail.put("generation", slot.getPoolResourceGeneration());
    detail.put("attempt", attempt);
    detail.put("action", "REVOKE");
    AuditEventRecord.Builder builder =
        auditRecord(AuditEventType.RELEASE, outcome, slot, triggerSource, startMillis)
            .failureReason(reason)
            .detailJson(withDetailFields(releaseDetailJson(slot), detail));
    if (AuditEventRecord.OUTCOME_SUCCESS.equals(outcome)) {
      builder.slotLifetimeMs(Duration.between(slot.getCreatedAt(), Instant.now()).toMillis());
    }
    auditService.record(builder.build());
  }

  public Optional<SlotEntity> lockSlot(String slotId) {
    return slotRepository.findBySlotIdForUpdate(slotId);
  }

  public Optional<SlotEntity> findColdStartPlaceholder(String resourceId) {
    return slotRepository.findFirstByPoolResourceIdAndStatus(resourceId, SlotStatus.ALLOCATING);
  }

  public void saveClaimedSlot(SlotEntity slot) {
    slotRepository.save(slot);
  }

  public void deleteSlot(String slotId) {
    slotRepository.deleteById(slotId);
  }

  public void driverPoolDeprovision(SlotEntity slot, long poolAttempt) {
    String requestId = NanoIdGenerator.next("req-");
    driverResolver
        .resolve(slot)
        .deprovision(
            assembler.shellRequestOf(
                slot,
                PoolAction.REVOKE,
                poolAttempt,
                null,
                null,
                null,
                requestId,
                requestId,
                poolAgentId(slot)));
  }

  private String poolAgentId(SlotEntity slot) {
    if (slot.getInstanceName() == null) {
      return null;
    }
    return instanceService
        .findInstance(slot.getCategory(), slot.getInstanceName())
        .map(InstanceEntity::getAgentId)
        .orElse(null);
  }

  private void saveSlotNormalized(SlotEntity slot) {
    try {
      slotRepository.save(slot);
    } catch (RuntimeException ex) {
      DataIntegrityViolationException normalized =
          SqliteConstraintViolations.asConstraintViolation(ex);
      if (normalized != null) {
        throw normalized;
      }
      throw ex;
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String fallbackDetailJson(String tenantId, SlotEntity slot) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("tenantId", tenantId);
    detail.put("slotId", slot.getSlotId());
    detail.put("category", slot.getCategory());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  public void validateIdempotencyKey(String key) {
    if (key == null) {
      return;
    }
    boolean ok =
        !key.isEmpty() && key.length() <= 128 && key.chars().allMatch(c -> c >= 0x20 && c <= 0x7E);
    if (!ok) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "idempotencyKey (length="
              + key.length()
              + ") is invalid: must be 1-128 printable"
              + " ASCII characters");
    }
  }

  public Optional<SlotEntity> findIdempotentSlot(String owner, String category, String key) {
    return slotRepository.findByOwnerAndCategoryAndIdempotencyKey(owner, category, key);
  }

  public Slot dispatchIdempotentHit(
      String key, SlotEntity hit, SlotSpec incoming, String requestSnapshotId) {
    if (hit.getExpiresAt().isBefore(Instant.now())) {
      log.info(
          "[slot-service] idempotent acquire hit expired: key={}, slotId={}, expiresAt={}",
          key,
          hit.getSlotId(),
          hit.getExpiresAt());
      throw new BusinessException(
          SlotErrorCode.SLOT_TTL_EXPIRED,
          "slot "
              + hit.getSlotId()
              + " bound to idempotencyKey '"
              + key
              + "' has expired, reclamation pending; retry after reclamation to acquire a fresh"
              + " slot");
    }
    if (hit.getStatus().isTransitional()) {
      log.info(
          "[slot-service] idempotent acquire hit transitional: key={}, slotId={}, status={}",
          key,
          hit.getSlotId(),
          hit.getStatus());
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "slot "
              + hit.getSlotId()
              + " bound to idempotencyKey '"
              + key
              + "' is in transitional state "
              + hit.getStatus()
              + ", retry later");
    }
    if (!sameSpec(incoming, hit.getSpec())) {
      log.info(
          "[slot-service] idempotent acquire spec mismatch: key={}, slotId={}",
          key,
          hit.getSlotId());
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "idempotencyKey '"
              + key
              + "' is already bound to a different acquire request (slot "
              + hit.getSlotId()
              + "); resend the original request unchanged, use a new key, or"
              + " release slot "
              + hit.getSlotId()
              + " first");
    }

    if (!Objects.equals(requestSnapshotId, hit.getBoundSnapshotId())) {
      log.info(
          "[slot-service] idempotent acquire snapshot binding mismatch: key={}, slotId={},"
              + " boundSnapshot={}, requestSnapshot={}",
          key,
          hit.getSlotId(),
          hit.getBoundSnapshotId(),
          requestSnapshotId);
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "idempotencyKey '"
              + key
              + "' is bound to slot "
              + hit.getSlotId()
              + " acquired from snapshot "
              + hit.getBoundSnapshotId()
              + "; retrying with snapshot "
              + requestSnapshotId
              + " is a different request —"
              + " use a new key or release the bound slot first");
    }
    log.info(
        "[slot-service] idempotent acquire hit: key={}, slotId={}, status={}",
        key,
        hit.getSlotId(),
        hit.getStatus());
    return toSlot(hit);
  }

  public boolean sameSpec(SlotSpec incoming, SlotSpec persisted) {
    if (incoming == null || persisted == null) {
      return incoming == null && persisted == null;
    }
    JsonNode incomingTree = KailashMetaJson.mapper().valueToTree(incoming);
    JsonNode persistedTree = KailashMetaJson.mapper().valueToTree(persisted);

    if (incomingTree.isObject()) {
      ((ObjectNode) incomingTree).remove("pool");
    }
    if (persistedTree.isObject()) {
      ((ObjectNode) persistedTree).remove("pool");
    }
    return incomingTree.equals(persistedTree);
  }

  public static boolean isIdempotencyKeyViolation(DataIntegrityViolationException e) {
    String msg = e.getMessage() == null ? "" : e.getMessage();
    return msg.contains("uk_ka_slot_idempotency_key") || msg.contains("ka_slot.idempotency_key");
  }

  public AcquireResult driverAcquire(SlotEntity slot, String snapshotRef) {
    if (slot.getPoolResourceId() != null) {
      if (snapshotRef != null) {
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "当前版本不支持池化快照申请");
      }
      AcquireResult pooled = pooledResultOf(slot);
      slot.setCredentials(pooled.credentials());
      slot.setResourceName(pooled.resourceName());
      assembler.applyConnection(slot, pooled);
      return pooled;
    }
    SlotDriver driver = driverResolver.resolve(slot);

    ShellRequest shellReq = assembler.shellRequestOf(slot);
    log.info(
        "[slot-service] driver acquire slotId={}, category={}, instance={}, identity=admin",
        slot.getSlotId(),
        slot.getCategory(),
        shellReq.instance() == null ? "-" : shellReq.instance().name());
    AcquireResult out =
        snapshotRef != null
            ? driver.acquireWithSnapshot(shellReq, assembler.payloadOf(slot.getSpec()), snapshotRef)
            : driver.acquire(shellReq);
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());

    assembler.applyConnection(slot, out);
    return out;
  }

  private AcquireResult pooledResultOf(SlotEntity slot) {
    return new AcquireResult(
        slot.getCredentials(),
        slot.getResourceName(),
        slot.getConnection(),
        slot.getPoolResourceId(),
        slot.getPoolResourceGeneration(),
        poolPrewarmServices.getObject().requireAttempt(slot.getPoolResourceId()));
  }

  public void driverProvisionAfterAcquire(SlotEntity slot, AcquireResult out) {
    SlotDriver driver = driverResolver.resolve(slot);
    SeedPayload payload = assembler.payloadOf(slot.getSpec());
    if (payload == null || driver.performsInlineSeedProvision()) {
      return;
    }
    log.info(
        "[slot-service] driver provision slotId={}, category={}, resource={}, identity=slot",
        slot.getSlotId(),
        slot.getCategory(),
        out.resourceName());
    if (slot.getPoolResourceId() != null) {
      String requestId = NanoIdGenerator.next("req-");
      driver.provision(
          assembler.seedRequestOf(slot, out.poolAttempt(), requestId, requestId, poolAgentId(slot)),
          payload);
    } else {
      driver.provision(
          assembler.seedRequestOf(slot, out, assembler.shellRequestOf(slot).instance()), payload);
    }
  }

  public void persistAcquireWriteBack(String slotId, AcquireResult out) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.ALLOCATING, "persist write-back");
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());

    assembler.applyConnection(slot, out);
    slotRepository.save(slot);
    log.info(
        "[slot-service] acquire write-back persisted slotId={}, category={}, resource={}",
        slotId,
        slot.getCategory(),
        slot.getResourceName());
  }

  public SlotEntity finalizeAcquire(
      String slotId,
      AcquireResult out,
      boolean seeded,
      String snapshotId,
      long startMillis,
      PlacementIdentity identity) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.ALLOCATING, "finalize");
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());

    assembler.applyConnection(slot, out);
    slot.setStatus(seeded ? SlotStatus.PROVISIONED : SlotStatus.ALLOCATED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());

    slot.setBoundSnapshotId(snapshotId);

    slot.setResourceGeneration(slot.getResourceGeneration() + 1);
    slotRepository.save(slot);

    auditService.record(
        auditRecord(
                AuditEventType.ACQUIRE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .detailJson(acquireDetailJson(slot.getSpec(), slot, snapshotId))
            .build());

    if (!identity.platform() && identity.clientId() != null && slot.getInstanceName() != null) {
      affinityService.remember(
          identity.tenantId(),
          identity.clientId(),
          slot.getCategory(),
          slot.getInstanceName(),
          operatorOf(TriggerSource.API));
    }
    log.info(
        "[slot-service] acquire slotId={}, category={}, status={}, resource={}",
        slot.getSlotId(),
        slot.getCategory(),
        slot.getStatus(),
        slot.getResourceName());
    return slot;
  }

  public void abortAcquire(
      SlotEntity slot, RuntimeException cause, long startMillis, boolean deprovisionSucceeded) {
    DeletedGroup deletedGroup =
        deprovisionSucceeded && slot.getPoolResourceId() == null
            ? deleteSlotRowAndPruneGroup(slot.getSlotId(), TriggerSource.API)
            : null;

    auditService.record(
        auditRecord(
                AuditEventType.ACQUIRE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(
                withDeletedGroupDetail(acquireDetailJson(slot.getSpec(), slot, null), deletedGroup))
            .build());
  }

  private void validateTimeout(SlotSpec spec) {
    Integer timeoutSeconds = spec.timeoutSeconds();
    if (timeoutSeconds != null
        && (timeoutSeconds < 1 || timeoutSeconds > timeoutProperties.getMaxTimeout().toSeconds())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "timeoutSeconds must be in [1, "
              + timeoutProperties.getMaxTimeout().toSeconds()
              + "], got: "
              + timeoutSeconds);
    }
  }

  private void requireKnownCategory(String category) {
    if (specModules.byCategory(category).isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.UNKNOWN_CATEGORY, "unknown category: " + category);
    }
  }

  private SpecModule requireSpecModule(String category) {
    return specModules.byCategory(category).get();
  }

  private void validateVersion(SlotSpec spec, String category) {
    Optional<List<String>> supportedOpt = instanceService.supportedVersionsOf(category);
    if (supportedOpt.isEmpty()) {
      return;
    }
    List<String> supported = supportedOpt.get();
    if (supported.isEmpty()) {
      if (spec.version() != null) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "category " + category + " does not support version selection");
      }
    } else if (!VersionMatcher.matches(supported, spec.version())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "category "
              + category
              + " supported versions: "
              + supported
              + ", received: "
              + spec.version());
    }
  }

  public void checkTotalCapacity(String category) {
    Integer maxTotal =
        environment.getProperty("kailash.slot." + category + ".max-total", Integer.class);
    if (maxTotal == null) {
      return;
    }
    instanceService.lockAllForCategory(category);
    long total = slotRepository.countByCategory(category);
    if (total >= maxTotal) {
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY,
          "category "
              + category
              + " total slots "
              + total
              + " reached max-total limit "
              + maxTotal
              + " (kailash.slot."
              + category
              + ".max-total) (release a slot, or wait with whenFull=WAIT)");
    }
  }

  private SlotEntity assembleSlot(
      SlotSpec spec,
      PlacedInstance placed,
      String owner,
      PlacementIdentity identity,
      Long credentialGroupId) {
    String slotId = NanoIdGenerator.next("slot-");
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(spec.category());

    slot.setCallerApp(spec.callerApp());
    slot.setCallerRun(spec.callerRun());

    slot.setOwner(owner);

    slot.setTenantId(identity.tenantId());
    if (placed != null) {
      slot.setSite(placed.entity().getSite());
      slot.setProvider(placed.providerFallback());
    }
    slot.setCreatedAt(Instant.now());

    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofSeconds(spec.timeoutSeconds())));
    slot.setResourceName(spec.resourceName(slotId));
    slot.setSpec(spec);
    slot.setCredentialGroupId(credentialGroupId);
    if (placed != null) {
      slot.setInstanceName(placed.entity().getName());

      int slotCount =
          specModules.byCategory(spec.category()).map(SpecModule::resourceSlotCount).orElse(0);
      if (slotCount > 0) {
        OptionalInt slotPos =
            SlotDrivers.pickResourceSlot(placed.existingResourceNames(), slotCount);
        if (slotPos.isPresent()) {
          slot.setResourceName(String.valueOf(slotPos.getAsInt()));
        }
      }
    }
    return slot;
  }

  public void claimProvisioning(SlotEntity slot, ProvisionRequest request) {
    String slotId = slot.getSlotId();
    requireKnownCategory(slot.getCategory());
    checkEnabled(slot.getCategory());

    SeedSpec seed = request == null ? null : request.spec();
    if (seed != null && !seed.category().equals(slot.getCategory())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "provision seed category ["
              + seed.category()
              + "] does not match slot category ["
              + slot.getCategory()
              + "]");
    }
    seedLimitValidator.validateProvision(seed);
    if (driverResolver.resolve(slot) instanceof RemoteAgentDispatcher) {
      seedLimitValidator.validateProvisionAgentWire(
          seed, slot, requireSpecModule(slot.getCategory()));
    }
    if (slotRepository.claimTransition(
            slotId, SlotStatus.ALLOCATED, SlotStatus.PROVISIONING, Instant.now())
        == 0) {
      requireClaimable(slotId, SlotStatus.ALLOCATED);
    }
  }

  public void driverProvision(SlotEntity slot, SeedSpec seed) {

    SeedPayload payload = assembler.payloadOf(slot, seed);
    if (payload == null) {
      return;
    }
    SlotDriver driver = driverResolver.resolve(slot);
    log.info(
        "[slot-service] driver provision slotId={}, category={}, resource={}, identity=slot",
        slot.getSlotId(),
        slot.getCategory(),
        slot.getResourceName());
    if (slot.getPoolResourceId() != null) {
      driver.provision(
          assembler.seedRequestOf(
              slot, poolPrewarmServices.getObject().requireAttempt(slot.getPoolResourceId())),
          payload);
    } else {
      driver.provision(assembler.seedRequestOf(slot), payload);
    }
  }

  public void finalizeProvision(String slotId, SeedSpec seed, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.PROVISIONING, "finalize");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slotRepository.save(slot);
    auditService.record(
        auditRecord(
                AuditEventType.PROVISION,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .detailJson(provisionDetailJson(seed, false))
            .build());
    log.info("[slot-service] provision slotId={}", slotId);
  }

  public void failProvision(
      SlotEntity slot, SeedSpec seed, RuntimeException cause, long startMillis) {
    String slotId = slot.getSlotId();
    slotRepository
        .findBySlotIdForUpdate(slotId)
        .ifPresentOrElse(
            row -> {
              markFailedAndSave(row);
              log.warn(
                  "[slot-failure] slot {} marked FAILED (independent provision failure)", slotId);
            },
            () ->
                log.info(
                    "[slot-failure] slot {} already deleted by concurrent return, skip FAILED"
                        + " marking",
                    slotId));

    auditService.record(
        auditRecord(
                AuditEventType.PROVISION,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(provisionDetailJson(seed, true))
            .build());
  }

  public boolean markRevokedProvisioningFailed(String slotId) {
    Optional<SlotEntity> found = slotRepository.findBySlotIdForUpdate(slotId);
    if (found.isEmpty()) {
      return false;
    }
    SlotEntity slot = found.get();
    if (slot.getStatus() == SlotStatus.FAILED) {
      return true;
    }
    if (slot.getStatus() != SlotStatus.RELEASING
        || slot.getPrevStatus() != SlotStatus.PROVISIONING) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "pooled provisioning revoke must finish from RELEASING(prev=PROVISIONING), slotId="
              + slotId
              + ", status="
              + slot.getStatus()
              + ", prevStatus="
              + slot.getPrevStatus());
    }
    slot.setStatus(SlotStatus.FAILED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slotRepository.save(slot);
    return true;
  }

  public boolean markMissingResourceFailed(String slotId) {
    long startMillis = System.currentTimeMillis();
    boolean updated =
        slotRepository.markFailedIfStatusIn(slotId, RECONCILE_FAILED_ELIGIBLE, Instant.now()) > 0;
    if (updated) {
      log.warn(
          "[slot-service] reconcile marked slot {} FAILED (resource missing on the instance,"
              + " reported by driver reconcile)",
          slotId);
      slotRepository
          .findById(slotId)
          .ifPresent(row -> auditService.record(reconcileFailedAudit(row, startMillis)));
      return true;
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[slot-service] reconcile skipped FAILED marking for slot {} (row vanished or status"
              + " changed concurrently)",
          slotId);
    }
    return false;
  }

  public void claimRelease(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    logIfFailedRelease(slot);
    if (slotRepository.claimRelease(
            slot.getSlotId(), SlotStatus.RELEASING, transitionalStates(), Instant.now())
        == 0) {
      requireClaimable(slot.getSlotId(), null);
    }
  }

  public void closeRelayBridge(String slotId, TriggerSource triggerSource) {
    RelayLifecycle relay = relayLifecycleProvider.getIfAvailable();
    if (relay != null) {
      relay.closeSlot(
          slotId, triggerSource == TriggerSource.SWEEPER ? "slot ttl expired" : "slot returned");
    }
  }

  public void driverDeprovision(SlotEntity slot) {
    if (slot.getPoolResourceId() != null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "pooled slot must be deprovisioned through PoolFacade REVOKE, slotId="
              + slot.getSlotId()
              + ", poolResourceId="
              + slot.getPoolResourceId());
    }
    if (slot.getStatus() == SlotStatus.ALLOCATING) {
      Optional<AcquireResult> succeeded =
          agentOperationService.latestSucceededAcquireResult(slot.getSlotId());
      Optional<AcquireResult> recovered =
          succeeded.isPresent()
              ? succeeded
              : agentOperationService.latestFailedAcquireRecovery(slot.getSlotId());
      recovered.ifPresent(
          out -> {
            slot.setCredentials(out.credentials());
            slot.setResourceName(out.resourceName());
            assembler.applyConnection(slot, out);
            log.info(
                "[slot-service] deprovision recovers acquire write-back from {} ACQUIRE journal,"
                    + " slotId={}, category={}, resource={}",
                succeeded.isPresent() ? "SUCCEEDED" : "FAILED",
                slot.getSlotId(),
                slot.getCategory(),
                out.resourceName());
          });
    }
    driverResolver.resolve(slot).deprovision(assembler.shellRequestOf(slot));
  }

  public void guardDeprovision(SlotEntity slot) {
    long generation = slot.getResourceGeneration();
    if (slotRepository.guardResourceGeneration(slot.getSlotId(), generation) == 0) {
      log.warn(
          "[slot-service] refuse stale deprovision: slotId={}, expectedGeneration={}",
          slot.getSlotId(),
          generation);
      throw new NotFoundException(
          SlotErrorCode.SLOT_NOT_FOUND,
          "slot "
              + slot.getSlotId()
              + " vanished or resource generation changed; refuse stale deprovision at generation "
              + generation);
    }
  }

  public void revertRelease(
      String slotId, RuntimeException cause, TriggerSource triggerSource, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    boolean credentialGroupLeft = slot.getCredentialGroupLeftAt() != null;
    boolean deprovisionFailed =
        cause instanceof InternalErrorException internalError
            && internalError.getErrorCode() == SlotErrorCode.DEPROVISION_FAILED;
    String detailJson;
    if (credentialGroupLeft || deprovisionFailed) {

      slot.setStatus(SlotStatus.FAILED);
      slot.setPrevStatus(null);
      slot.setStateChangedAt(Instant.now());
      detailJson =
          withDetailFields(
              releaseDetailJson(slot),
              Map.of("credentialGroupLeft", credentialGroupLeft, "releaseResultUnknown", true));
    } else {
      reinstatePrevStatus(slot);
      slot.setExpiresAt(Instant.now().plus(timeoutProperties.getScanInterval()));
      detailJson = releaseDetailJson(slot);
    }
    slotRepository.save(slot);
    log.error(
        "[slot-service] cleanup threw, slot {} resource {} may still exist",
        slot.getSlotId(),
        slot.getResourceName(),
        cause);
    auditService.record(
        auditRecord(
                AuditEventType.RELEASE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                triggerSource,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(detailJson)
            .build());
  }

  public void finalizeRelease(String slotId, TriggerSource triggerSource, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RELEASING, "finalize");
    DeletedGroup deletedGroup = deleteSlotRowAndPruneGroup(slot.getSlotId(), triggerSource);
    recordReleaseSuccess(slot, triggerSource, startMillis, deletedGroup);
    log.info("[slot-service] return slotId={}", slotId);
  }

  private DeletedGroup deleteSlotRowAndPruneGroup(String slotId, TriggerSource triggerSource) {

    SlotEntity slot = lockSlotOrThrow(slotId);
    if (slot.getInstanceName() != null) {
      instanceService.lockInstance(slot.getCategory(), slot.getInstanceName());
    }
    for (SnapshotEntity snap : snapshotRepository.findBySlotId(slotId)) {
      if (snap.isAutoDeleteOnRelease()) {
        deleteSnapshot(snap, true, triggerSource);
      }
    }
    slotRepository.deleteById(slotId);
    slotRepository.flush();
    Long groupId = slot.getCredentialGroupId();
    if (groupId == null || slotRepository.existsByCredentialGroupId(groupId)) {
      return null;
    }
    CredentialGroupEntity group =
        credentialGroupRepository
            .findByIdForUpdate(groupId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE, "credential group not found: " + groupId));
    if (group.getState() == CredentialGroupState.ACTIVE) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "empty ACTIVE credential group " + groupId + " is corrupt");
    }
    DeletedGroup deleted = new DeletedGroup(groupId, group.getState());
    credentialGroupRepository.delete(group);
    credentialGroupRepository.flush();
    return deleted;
  }

  private record DeletedGroup(Long id, CredentialGroupState state) {}

  private static String withDeletedGroupDetail(String detailJson, DeletedGroup deletedGroup) {
    if (deletedGroup == null || deletedGroup.state() != CredentialGroupState.RELEASING) {
      return detailJson;
    }
    return withDetailFields(
        detailJson,
        Map.of(
            "credentialGroupId", deletedGroup.id(),
            "credentialGroupState", deletedGroup.state().name(),
            "accountMayRemain", true));
  }

  private static String withDetailFields(String detailJson, Map<String, Object> fields) {
    ObjectMapper mapper = KailashMetaJson.mapper();
    ObjectNode detail = (ObjectNode) mapper.readTree(detailJson);
    fields.forEach((key, value) -> detail.set(key, mapper.valueToTree(value)));
    return mapper.writeValueAsString(detail);
  }

  public void deleteSnapshot(SnapshotEntity snap, boolean cascade, TriggerSource triggerSource) {
    snapshotRepository.deleteById(snap.getSnapshotId());
    auditService.record(snapshotDeleteRecord(snap, cascade, triggerSource));
    if (snap.getAgentId() != null) {
      pushAgentSnapshotRefsAfterCommit(snap.getAgentId());
    }
  }

  private AuditEventRecord snapshotDeleteRecord(
      SnapshotEntity snap, boolean cascade, TriggerSource triggerSource) {
    String attributionAgentId = snap.getAgentId();
    return AuditEventRecord.builder()
        .eventType(AuditEventType.SNAPSHOT_DELETE)
        .outcome(AuditEventRecord.OUTCOME_SUCCESS)
        .slotId(snap.getSlotId())
        .category(snap.getCategory())
        .operator(operatorOf(triggerSource))
        .ownerUserId(snap.getOwner())
        .tenantId(snap.getTenantId())
        .agentId(attributionAgentId)
        .executionPool(executionPoolOf(attributionAgentId))
        .triggerSource(triggerSource)
        .snapshotId(snap.getSnapshotId())
        .detailJson(snapshotDeleteDetailJson(snap, cascade))
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String snapshotDeleteDetailJson(SnapshotEntity snap, boolean cascade) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("sizeBytes", snap.getSizeBytes());
    detail.put("autoDeleteOnRelease", snap.isAutoDeleteOnRelease());
    detail.put("cascade", cascade);
    detail.put("snapshotRef", snap.getSnapshotRef());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private void pushAgentSnapshotRefsAfterCommit(String agentId) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      log.warn(
          "[slot-service] no tx active, pushing agent snapshot refs immediately, agentId={}",
          agentId);
      agentOperationService.pushSnapshotRefs(agentId);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            if (log.isDebugEnabled()) {
              log.debug(
                  "[slot-service] snapshot delete committed, pushing agent refs list, agentId={}",
                  agentId);
            }
            agentOperationService.pushSnapshotRefs(agentId);
          }
        });
  }

  private void recordReleaseSuccess(
      SlotEntity slot, TriggerSource triggerSource, long startMillis, DeletedGroup deletedGroup) {
    auditService.record(
        auditRecord(
                AuditEventType.RELEASE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                triggerSource,
                startMillis)
            .slotLifetimeMs(Duration.between(slot.getCreatedAt(), Instant.now()).toMillis())
            .detailJson(withDeletedGroupDetail(releaseDetailJson(slot), deletedGroup))
            .build());
  }

  private void logIfFailedRelease(SlotEntity slot) {
    if (slot.getStatus() == SlotStatus.FAILED) {
      log.warn(
          "[slot-service] returning FAILED slot {}, cleaning dirty resource", slot.getSlotId());
    }
  }

  private SlotEntity requireStatus(String slotId, SlotStatus expected, String phase) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    if (slot.getStatus() != expected) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + slotId
              + " expected "
              + expected
              + " at "
              + phase
              + ", actual: "
              + slot.getStatus());
    }
    return slot;
  }

  private void reinstatePrevStatus(SlotEntity slot) {
    slot.setStatus(slot.getPrevStatus());
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
  }

  private void markFailedAndSave(SlotEntity row) {
    row.setStatus(SlotStatus.FAILED);
    row.setPrevStatus(null);
    row.setStateChangedAt(Instant.now());
    slotRepository.save(row);
  }

  public void requireStable(String slotId, SlotStatus current) {
    if (transitionalStates().contains(current)) {
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "slot " + slotId + " is in transitional state " + current + ", retry later");
    }
  }

  private AuditEventRecord.Builder auditRecord(
      AuditEventType type,
      String outcome,
      SlotEntity slot,
      TriggerSource source,
      long startMillis) {
    String attributionAgentId = agentIdOf(slot);
    return AuditEventRecord.builder()
        .eventType(type)
        .outcome(outcome)
        .slotId(slot.getSlotId())
        .category(slot.getCategory())
        .callerApp(slot.getCallerApp())
        .callerRun(slot.getCallerRun())
        .operator(operatorOf(source))
        .ownerUserId(slot.getOwner())
        .tenantId(slot.getTenantId())
        .agentId(attributionAgentId)
        .executionPool(executionPoolOf(attributionAgentId))
        .triggerSource(source)
        .durationMs(System.currentTimeMillis() - startMillis)
        .resourceName(slot.getResourceName());
  }

  private String operatorOf(TriggerSource triggerSource) {
    return triggerSource == TriggerSource.SWEEPER ? "system" : AuthContext.get().username();
  }

  private String executionPoolOf(String agentId) {
    if (agentId == null) {
      return null;
    }
    if (AgentSlotDriverResolver.EMBEDDED_AGENT_ID.equals(agentId)) {
      return EXECUTION_POOL_EMBEDDED;
    }
    String pool = agentRepository.findById(agentId).map(AgentEntity::getPool).orElse(null);

    return AgentEntity.POOL_TENANT.equals(pool) || AgentPlacementMeta.POOL_PROVIDER.equals(pool)
        ? pool
        : null;
  }

  public SnapshotEntity claimSnapshotting(SlotEntity slot, boolean autoDeleteOnRelease) {
    checkEnabled(slot.getCategory());
    snapshotQuotaGuard.checkQuotaOnCreate(slot.getOwner());
    claimStateNeutral(slot, SlotStatus.SNAPSHOTTING);
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(NanoIdGenerator.next("snap-"));
    snap.setSlotId(slot.getSlotId());
    snap.setOwner(slot.getOwner());
    snap.setCategory(slot.getCategory());

    snap.setTenantId(slot.getTenantId());
    snap.setSnapshotRef(null);
    snap.setAutoDeleteOnRelease(
        autoDeleteOnRelease);

    snap.setSourceInstanceName(slot.getInstanceName());
    snap.setCreatedAt(Instant.now());
    snapshotRepository.save(snap);
    return snap;
  }

  public SnapshotOutcome driverSnapshot(SlotEntity slot) {
    String ref = driverResolver.resolve(slot).snapshot(assembler.shellRequestOf(slot));
    return new SnapshotOutcome(ref, agentOperationService.snapshotSizeBytes(slot.getSlotId(), ref));
  }

  public record SnapshotOutcome(String ref, Long sizeBytes) {}

  public SnapshotEntity finalizeSnapshot(
      String slotId, String snapId, String ref, Long agentSizeBytes, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.SNAPSHOTTING, "finalize");
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    SnapshotEntity snap =
        snapshotRepository
            .findById(snapId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PENDING snapshot row missing at finalize (manually deleted from DB?): "
                            + snapId));
    snap.setSnapshotRef(ref);

    snap.setAgentId(agentIdOf(slot));
    if (agentSizeBytes != null) {

      snap.setSizeBytes(agentSizeBytes);
    } else if (snapshotStoreProvider.getIfAvailable() != null) {

      try {
        snap.setSizeBytes(
            snapshotStoreProvider.getIfAvailable().size(ref));
      } catch (SnapshotStoreException e) {

        log.warn(
            "[slot-service] snapshot size unavailable (driver not store-backed or payload missing),"
                + " sizeBytes=null, slotId={}, ref={}",
            slotId,
            ref,
            e);
      }
    }
    snapshotRepository.save(snap);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_CREATE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .snapshotId(snapId)
            .detailJson(snapshotRefJson(ref))
            .build());
    log.info("[slot-service] snapshot slotId={}, snapId={}", slotId, snapId);
    return snap;
  }

  public void abortSnapshot(
      String slotId, String snapId, RuntimeException cause, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    snapshotRepository.deleteById(snapId);

    log.warn("[slot-service] snapshot failed, slotId={}", slotId, cause);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_CREATE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .build());
  }

  public void claimRestoring(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    claimStateNeutral(slot, SlotStatus.RESTORING);
  }

  public void driverRestore(SlotEntity slot, String ref) {
    SlotDriver driver = driverResolver.resolve(slot);

    driver.restoreSameNamespace(assembler.shellRequestOf(slot), ref);
    driver.restoreSameNamespace(assembler.seedRequestOf(slot), ref);
  }

  public String agentIdOf(SlotEntity slot) {
    if (slot.getInstanceName() == null) {
      return null;
    }
    return instanceService
        .findOrigin(slot.getCategory(), slot.getInstanceName())
        .map(InstanceOrigin::agentId)
        .orElse(null);
  }

  public void finalizeRestore(String slotId, String snapshotId, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RESTORING, "finalize");
    SnapshotEntity snap =
        snapshotRepository
            .findById(snapshotId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "snapshot row vanished during restore (manually deleted from DB?): "
                            + snapshotId));
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_RESTORE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .snapshotId(snapshotId)
            .detailJson(snapshotRefJson(snap.getSnapshotRef()))
            .build());
    log.info("[slot-service] restore snapshotId={}, slotId={}", snapshotId, slotId);
  }

  public void revertRestore(
      String slotId, String snapshotId, RuntimeException cause, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    reinstatePrevStatus(slot);
    slotRepository.save(slot);

    log.warn("[slot-service] restore failed, snapshotId={}", snapshotId, cause);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_RESTORE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .snapshotId(snapshotId)
            .build());
  }

  private void claimStateNeutral(SlotEntity slot, SlotStatus next) {
    String slotId = slot.getSlotId();
    SlotStatus current = slot.getStatus();
    requireStable(slotId, current);
    if (slotRepository.claimTransition(slotId, current, next, Instant.now()) == 0) {
      requireClaimable(slotId, current);
    }
  }

  public ProbeResult.HealthProbe probeHealth(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    return driverResolver.resolve(slot).probeHealth(assembler.toSlotForProbe(slot));
  }

  public ProbeResult.LogsProbe probeLogs(SlotEntity slot, int page, int size, String query) {
    checkEnabled(slot.getCategory());
    return driverResolver
        .resolve(slot)
        .probeLogs(assembler.shellRequestOf(slot), page, size, query);
  }

  public ProbeResult.StatsProbe probeStats(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    return driverResolver.resolve(slot).probeStats(assembler.toSlotForProbe(slot));
  }

  public Optional<SlotEntity> findSlot(String slotId) {
    return slotRepository.findById(slotId);
  }

  public Set<String> findAliveSlotIds(Collection<String> slotIds) {
    if (slotIds.isEmpty()) {
      return Set.of();
    }
    return slotRepository.findBySlotIdIn(slotIds).stream()
        .filter(row -> !row.getStatus().isTransitional())
        .map(SlotEntity::getSlotId)
        .collect(Collectors.toSet());
  }

  public NotFoundException slotNotFound(String slotId) {
    if (slotId == null || !SLOT_ID_PATTERN.matcher(slotId).matches()) {
      return new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "slot not found: " + slotId);
    }
    Optional<AuditQueryService.SweeperReclaim> reclaim = auditQueryService.sweeperReclaimOf(slotId);
    if (reclaim.isEmpty()) {
      return new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "slot not found: " + slotId);
    }
    AuditQueryService.SweeperReclaim sweeperReclaim = reclaim.get();
    boolean expiredAtReclaim =
        sweeperReclaim.expiresAt() != null
            && !sweeperReclaim.expiresAt().isAfter(sweeperReclaim.occurredAt());
    if (expiredAtReclaim) {
      return new NotFoundException(
          SlotErrorCode.SLOT_NOT_FOUND,
          "slot not found: "
              + slotId
              + "; slot expired (TTL) and was reclaimed by the sweeper at "
              + sweeperReclaim.occurredAt()
              + "; acquire a new slot (TTL is set by acquire timeoutSeconds)");
    }
    return new NotFoundException(
        SlotErrorCode.SLOT_NOT_FOUND,
        "slot not found: "
            + slotId
            + "; a release was in flight and the sweeper completed the reclaim at "
            + sweeperReclaim.occurredAt()
            + "; acquire a new slot if still needed");
  }

  public SlotEntity findSlotOrThrow(String slotId) {
    return slotRepository.findById(slotId).orElseThrow(() -> slotNotFound(slotId));
  }

  public SnapshotEntity findSnapshotOrThrow(String snapshotId) {
    return snapshotRepository
        .findById(snapshotId)
        .orElseThrow(
            () ->
                new NotFoundException(
                    SlotErrorCode.SNAPSHOT_NOT_FOUND, "snapshot not found: " + snapshotId));
  }

  public SlotEntity lockSlotOrThrow(String slotId) {
    return slotRepository.findBySlotIdForUpdate(slotId).orElseThrow(() -> slotNotFound(slotId));
  }

  public static Set<SlotStatus> transitionalStates() {
    Set<SlotStatus> states = EnumSet.noneOf(SlotStatus.class);
    for (SlotStatus status : SlotStatus.values()) {
      if (status.isTransitional()) {
        states.add(status);
      }
    }
    return states;
  }

  public void requireClaimable(String slotId, SlotStatus expected) {
    SlotEntity slot = slotRepository.findById(slotId).orElseThrow(() -> slotNotFound(slotId));
    requireStable(slotId, slot.getStatus());
    throw new ConflictException(
        SlotErrorCode.SLOT_STATE_CONFLICT,
        "slot not in " + expected + ", current status=" + slot.getStatus());
  }

  public List<SlotEntity> listExpiredSlots() {
    return slotRepository.findByExpiresAtLessThanOrderByExpiresAtAsc(Instant.now());
  }

  public List<SlotEntity> listSlotsForReconcile(String category, String instanceName) {
    return slotRepository.findByCategoryAndInstanceName(category, instanceName);
  }

  public List<SlotEntity> listStuckTransitional(Duration threshold) {
    return slotRepository.findStuckTransitional(
        transitionalStates(), Instant.now().minus(threshold));
  }

  public boolean claimStuckSlot(String slotId, SlotStatus status) {
    Duration threshold = timeoutProperties.getTransitionReconcile();
    return slotRepository.claimStuck(slotId, status, Instant.now().minus(threshold), Instant.now())
        == 1;
  }

  public void reconcileAllocating(String slotId, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.ALLOCATING, "reconcile");

    DeletedGroup deletedGroup = deleteSlotRowAndPruneGroup(slotId, TriggerSource.SWEEPER);
    recordReleaseSuccess(slot, TriggerSource.SWEEPER, startMillis, deletedGroup);
  }

  public void reconcileProvisioning(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.PROVISIONING, "reconcile");
    markFailedAndSave(slot);
  }

  public int reconcileSnapshotting(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.SNAPSHOTTING, "reconcile");
    int deletedPending = 0;
    for (SnapshotEntity snap : snapshotRepository.findBySlotId(slotId)) {
      if (snap.getSnapshotRef() == null) {
        snapshotRepository.deleteById(snap.getSnapshotId());
        deletedPending++;
      }
    }
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    return deletedPending;
  }

  public void reconcileRestoring(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RESTORING, "reconcile");
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String acquireDetailJson(SlotSpec spec, SlotEntity slot, String snapshotId) {
    ObjectMapper mapper = KailashMetaJson.mapper();
    Map<String, Object> detail = new LinkedHashMap<>();

    JsonNode specNode = mapper.readTree(mapper.writerFor(SlotSpec.class).writeValueAsString(spec));
    JsonNode rc = specNode.path("requestedCredentials");
    if (rc.isObject()) {
      ObjectNode rcObj = (ObjectNode) rc;
      rcObj.put("password", "***");
      rcObj.put("token", "***");
    }
    detail.put("spec", specNode);
    detail.put(
        "timeoutSeconds", Duration.between(slot.getCreatedAt(), slot.getExpiresAt()).toSeconds());
    detail.put("expiresAt", slot.getExpiresAt().toString());
    if (snapshotId != null) {
      detail.put(
          "snapshotId", snapshotId);
    }
    return mapper.writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String provisionDetailJson(SeedSpec seed, boolean markedFailed) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("seedCategory", seed == null ? null : seed.category());
    detail.put("empty", seed == null || seed.isEmpty());
    if (markedFailed) {
      detail.put("resultingStatus", SlotStatus.FAILED.name());
    }
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private AuditEventRecord reconcileFailedAudit(SlotEntity row, long startMillis) {
    return auditRecord(
            AuditEventType.PROVISION,
            AuditEventRecord.OUTCOME_FAILURE,
            row,
            TriggerSource.SWEEPER,
            startMillis)
        .failureReason("resource missing on the instance, reported by driver reconcile")
        .detailJson(reconcileFailedDetailJson())
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String reconcileFailedDetailJson() {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("source", "route-reconcile");
    detail.put("reason", "missing resource");
    detail.put("resultingStatus", SlotStatus.FAILED.name());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String releaseDetailJson(SlotEntity slot) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("expiresAt", slot.getExpiresAt() == null ? null : slot.getExpiresAt().toString());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String snapshotRefJson(String snapshotRef) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("snapshotRef", snapshotRef);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  public Slot toSlot(SlotEntity entity) {
    return assembler.toSlot(entity);
  }

  public SlotDriver resolveInstanceDriver(String category, String instanceName) {
    return driverResolver.resolve(category, instanceName);
  }
}
