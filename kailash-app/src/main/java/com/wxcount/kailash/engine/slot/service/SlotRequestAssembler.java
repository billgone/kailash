/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

@SuppressWarnings("PMD.CouplingBetweenObjects")
final class SlotRequestAssembler {

  private final SpecModuleRegistry specModules;
  private final InstanceRepository instanceRepository;
  private final CredentialGroupRepository credentialGroupRepository;

  SlotRequestAssembler(
      SpecModuleRegistry specModules,
      InstanceRepository instanceRepository,
      CredentialGroupRepository credentialGroupRepository) {
    this.specModules = specModules;
    this.instanceRepository = instanceRepository;
    this.credentialGroupRepository = credentialGroupRepository;
  }

  ShellRequest shellRequestOf(SlotEntity slot) {
    return shellRequestOf(slot, null, null, null);
  }

  ShellRequest shellRequestOf(
      SlotEntity slot, String requestId, String operationId, String agentId) {
    return new ShellRequest(
        slot.getSlotId(),
        slot.getResourceName(),
        slotUsernameOf(slot),
        shellSpecOf(slot.getSpec()),
        routingHandleOf(slot),
        slot.getSpec(),
        slot.getTenantId(),
        slot.getCredentialGroupId(),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        requestId,
        operationId,
        agentId);
  }

  ShellRequest shellRequestOf(
      SlotEntity slot,
      PoolAction poolAction,
      Long poolAttempt,
      String nextSchema,
      String nextRole,
      String nextPassword) {
    return shellRequestOf(
        slot, poolAction, poolAttempt, nextSchema, nextRole, nextPassword, null, null, null);
  }

  ShellRequest shellRequestOf(
      SlotEntity slot,
      PoolAction poolAction,
      Long poolAttempt,
      String nextSchema,
      String nextRole,
      String nextPassword,
      String requestId,
      String operationId,
      String agentId) {
    if (slot.getPoolResourceId() == null || slot.getPoolResourceGeneration() == null) {
      throw invalidPoolAssembly("slot has no pool resource identity");
    }
    if (poolAction == null || poolAttempt == null || poolAttempt < 1) {
      throw invalidPoolAssembly("poolAction and a positive poolAttempt are required");
    }
    if (poolAction == PoolAction.RECYCLE) {
      if (nextSchema == null
          || nextSchema.isBlank()
          || nextRole == null
          || nextRole.isBlank()
          || nextPassword == null
          || nextPassword.isBlank()) {
        throw invalidPoolAssembly("RECYCLE requires the complete next-generation identity");
      }
    } else if (nextSchema != null || nextRole != null || nextPassword != null) {
      throw invalidPoolAssembly(poolAction + " must not carry next-generation fields");
    }
    return new ShellRequest(
        slot.getPoolResourceId(),
        slot.getResourceName(),
        slotUsernameOf(slot),
        shellSpecOf(slot.getSpec()),
        routingHandleOf(slot),
        slot.getSpec(),
        slot.getTenantId(),
        slot.getCredentialGroupId(),
        poolAction,
        slot.getPoolResourceId(),
        slot.getPoolResourceGeneration(),
        poolAttempt,
        nextSchema,
        nextRole,
        nextPassword,
        slot.getPoolPrepareEndpoint(),
        slot.getPoolPreparePoolEndpoint(),
        requestId,
        operationId,
        agentId);
  }

  SeedRequest seedRequestOf(SlotEntity slot) {
    return new SeedRequest(
        slot.getSlotId(),
        slot.getResourceName(),
        slot.getCredentials(),
        slot.getConnection(),
        routingHandleOf(slot),
        slot.getTenantId());
  }

  SeedRequest seedRequestOf(SlotEntity slot, Long poolAttempt) {
    return seedRequestOf(slot, poolAttempt, null, null, null);
  }

  SeedRequest seedRequestOf(
      SlotEntity slot, Long poolAttempt, String requestId, String operationId, String agentId) {
    if (slot.getPoolResourceId() == null
        || slot.getPoolResourceGeneration() == null
        || poolAttempt == null
        || poolAttempt < 1) {
      throw invalidPoolAssembly(
          "pooled seed requires resource identity and a positive poolAttempt");
    }
    return new SeedRequest(
        slot.getPoolResourceId(),
        slot.getResourceName(),
        slot.getCredentials(),
        slot.getConnection(),
        routingHandleOf(slot),
        slot.getTenantId(),
        slot.getPoolResourceId(),
        slot.getPoolResourceGeneration(),
        poolAttempt,
        requestId,
        operationId,
        agentId);
  }

  SeedRequest seedRequestOf(SlotEntity slot, AcquireResult out, InstanceHandle instance) {
    return new SeedRequest(
        slot.getSlotId(),
        out.resourceName(),
        out.credentials(),
        slot.getConnection(),
        instance,
        slot.getTenantId());
  }

  SeedRequest seedRequestOf(
      SlotEntity slot, AcquireResult out, InstanceHandle instance, Long poolAttempt) {
    return seedRequestOf(slot, out, instance, poolAttempt, null, null, null);
  }

  SeedRequest seedRequestOf(
      SlotEntity slot,
      AcquireResult out,
      InstanceHandle instance,
      Long poolAttempt,
      String requestId,
      String operationId,
      String agentId) {
    if (out.poolResourceId() == null
        || out.poolGeneration() == null
        || poolAttempt == null
        || poolAttempt < 1) {
      throw invalidPoolAssembly("pooled inline seed requires write-back identity and poolAttempt");
    }
    return new SeedRequest(
        out.poolResourceId(),
        out.resourceName(),
        out.credentials(),
        slot.getConnection(),
        instance,
        slot.getTenantId(),
        out.poolResourceId(),
        out.poolGeneration(),
        poolAttempt,
        requestId,
        operationId,
        agentId);
  }

  private static BadRequestException invalidPoolAssembly(String detail) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, detail);
  }

  SeedPayload payloadOf(SlotSpec spec) {
    return specModuleOf(spec.category()).toSeedPayload(spec);
  }

  SeedPayload payloadOf(SlotEntity slot, SeedSpec requestSeed) {
    return specModuleOf(slot.getCategory()).toSeedPayload(slot.getSpec(), requestSeed);
  }

  void applyConnection(SlotEntity slot, AcquireResult out) {
    slot.setConnection(out.connection());
  }

  Slot toSlot(SlotEntity entity) {
    ResourceConnection connection = requireConnection(entity);
    return assemble(
        entity, connection, urlsOf(entity.getCategory(), connection, entity.getCredentials()));
  }

  Slot toSlotForProbe(SlotEntity entity) {
    return assemble(entity, entity.getConnection(), Map.of());
  }

  private Slot assemble(
      SlotEntity entity, ResourceConnection connection, Map<String, String> urls) {
    InstanceDescriptor instance =
        entity.getInstanceName() == null
            ? null
            : instanceRepository
                .findByCategoryAndName(entity.getCategory(), entity.getInstanceName())
                .map(row -> descriptorOf(row, row.isHealthy()))
                .orElse(null);
    return new Slot(
        entity.getSlotId(),
        entity.getCategory(),
        entity.getResourceName(),
        connection,
        urls,
        entity.getCredentials(),
        entity.getStatus(),
        entity.getExpiresAt(),
        entity.getTenantId(),
        entity.getSite(),
        entity.isProvider(),
        instance);
  }

  private static ResourceConnection requireConnection(SlotEntity entity) {
    ResourceConnection connection = entity.getConnection();
    if (connection == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + entity.getSlotId()
              + " has no persisted connection (data corruption or an un-finalized ALLOCATING row"
              + " read at the exit?)");
    }
    return connection;
  }

  private Map<String, String> urlsOf(
      String category, ResourceConnection connection, SlotCredentials credentials) {
    return specModuleOf(category).urlsOf(connection, credentials);
  }

  private static InstanceHandle routingHandleOf(SlotEntity slot) {
    if (slot.getInstanceName() == null) {
      return null;
    }
    return new InstanceHandle(
        slot.getInstanceName(), slot.getCategory(), null, null, null, null, null);
  }

  private ShellSpec shellSpecOf(SlotSpec spec) {
    if (spec == null) {
      return new ShellSpec(null, null, null, null, null, null);
    }
    return specModuleOf(spec.category()).toShellSpec(spec);
  }

  private SpecModule specModuleOf(String category) {
    return specModules
        .byCategory(category)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "no SpecModule registered for category: " + category));
  }

  private String slotUsernameOf(SlotEntity slot) {
    String username = slot.getCredentials() == null ? null : slot.getCredentials().username();
    if (username != null && !username.isBlank()) {
      return username;
    }
    Long credentialGroupId = slot.getCredentialGroupId();
    if (credentialGroupId == null) {
      return username;
    }
    return credentialGroupRepository
        .findById(credentialGroupId)
        .orElseThrow(
            () ->
                new NotFoundException(
                    SlotErrorCode.SLOT_NOT_FOUND,
                    "credential group "
                        + credentialGroupId
                        + " not found while resolving slotUsername for slot "
                        + slot.getSlotId()))
        .getUsername();
  }

  private static InstanceDescriptor descriptorOf(InstanceEntity entity, boolean healthy) {
    return new InstanceDescriptor(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        healthy,
        0L,
        entity.getCapacity(),
        entity.getAgentId(),
        entity.getTenantId(),
        entity.getSite());
  }
}
