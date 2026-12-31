/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository.GroupLocation;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupState;
import com.wxcount.kailash.sdk.spi.SpecModule;
import com.wxcount.kailash.sdk.validation.WeakPasswordBlacklist;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Slf4j
@Service

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class CredentialGroupService {

  private static final String EMBEDDED_AGENT = "agent-embedded";

  private final CredentialGroupRepository groupRepository;
  private final SlotRepository slotRepository;
  private final InstanceRepository instanceRepository;
  private final SpecModuleRegistry specModules;
  private final Clock clock;
  private final CredentialGroupPasswordPolicy passwordPolicy;

  @Autowired
  public CredentialGroupService(
      CredentialGroupRepository groupRepository,
      SlotRepository slotRepository,
      InstanceRepository instanceRepository,
      SpecModuleRegistry specModules) {
    this(groupRepository, slotRepository, instanceRepository, specModules, Clock.systemUTC());
  }

  CredentialGroupService(
      CredentialGroupRepository groupRepository,
      SlotRepository slotRepository,
      InstanceRepository instanceRepository,
      SpecModuleRegistry specModules,
      Clock clock) {
    this.groupRepository = groupRepository;
    this.slotRepository = slotRepository;
    this.instanceRepository = instanceRepository;
    this.specModules = specModules;
    this.clock = clock;
    this.passwordPolicy = new CredentialGroupPasswordPolicy(clock);
  }

  public CredentialGroupJoinResult join(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      String requestedPassword) {
    GroupLock lock = lockGroup(principal, credentialGroupId, slotId, false);
    CredentialGroupEntity group = lock.group();
    SlotEntity slot = lock.slot();
    CredentialGroupState state = group.getState();
    log.info(
        "[credential-group] join locked: credentialGroupId={}, slotId={}, category={}, instance={},"
            + " state={}",
        credentialGroupId,
        slotId,
        group.getCategory(),
        group.getInstanceName(),
        state);

    if (state == CredentialGroupState.RELEASING) {
      return inProgress(group);
    }
    rejectWeakPassword(requestedPassword);
    if (state == CredentialGroupState.PENDING) {
      return joinPending(group, slot, requestedPassword);
    }
    PasswordCheck check = checkPassword(group, requestedPassword);
    if (check == PasswordCheck.LOCKED) {
      throw locked(group);
    }
    if (check == PasswordCheck.MISMATCH) {
      throw passwordMismatch(group);
    }
    return reuse(group);
  }

  public void confirm(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      String actualPassword,
      String groupHex) {
    GroupLock lock = lockGroup(principal, credentialGroupId, slotId, false);
    CredentialGroupEntity group = lock.group();
    requirePassword(actualPassword);
    boolean usesGroupHex = usesGroupHex(group.getCategory());
    String expectedHex = usesGroupHex ? requireGroupHex(groupHex) : null;
    log.info(
        "[credential-group] confirm locked: credentialGroupId={}, slotId={}, state={},"
            + " usesGroupHex={}",
        credentialGroupId,
        slotId,
        group.getState(),
        usesGroupHex);

    if (group.getState() == CredentialGroupState.PENDING) {
      SlotEntity creator = currentCreator(group);
      if (!Objects.equals(creator.getSlotId(), lock.slot().getSlotId())) {
        throw corrupted(
            "slot "
                + lock.slot().getSlotId()
                + " cannot confirm PENDING credential group "
                + group.getId()
                + "; creator is "
                + creator.getSlotId());
      }
      group.setPassword(actualPassword);
      group.setGroupHex(expectedHex);
      group.setState(CredentialGroupState.ACTIVE);
      log.info(
          "[credential-group] group activated: credentialGroupId={}, slotId={}, usesGroupHex={}",
          credentialGroupId,
          slotId,
          usesGroupHex);
      return;
    }
    if (group.getState() == CredentialGroupState.RELEASING) {
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "credential group " + credentialGroupId + " is releasing, confirm is not allowed");
    }
    if (!passwordPolicy.matches(group.getPassword(), actualPassword)
        || !Objects.equals(group.getGroupHex(), expectedHex)) {
      throw corrupted(
          "confirm does not match ACTIVE credential group "
              + credentialGroupId
              + " (password or group hex differs)");
    }
  }

  public CredentialGroupLeaveResult leave(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      boolean accountCreated) {
    GroupLock lock = lockGroup(principal, credentialGroupId, slotId, true);
    CredentialGroupEntity group = lock.group();
    SlotEntity slot = lock.slot();
    boolean repeatedLeave = slot != null && slot.getCredentialGroupLeftAt() != null;
    validateLeaveCreator(group, slot, repeatedLeave, accountCreated);
    markSlotLeft(slot, clock.instant());
    activatePendingAfterLeave(group, slot, repeatedLeave, accountCreated);

    List<SlotEntity> remaining =
        slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            credentialGroupId, SlotStatus.FAILED);
    List<String> memberResourceNames =
        remaining.stream()
            .filter(member -> member.getStatus() != SlotStatus.ALLOCATING)
            .map(SlotEntity::getResourceName)
            .toList();
    boolean last = remaining.isEmpty();
    if (last && group.getState() == CredentialGroupState.ACTIVE) {
      group.setState(CredentialGroupState.RELEASING);
    }
    log.info(
        "[credential-group] leave completed: credentialGroupId={}, slotId={}, accountCreated={},"
            + " last={}, remainingCount={}, state={}, slotPresent={}",
        credentialGroupId,
        slotId,
        accountCreated,
        last,
        remaining.size(),
        group.getState(),
        slot != null);
    return new CredentialGroupLeaveResult(last, memberResourceNames);
  }

  private void validateLeaveCreator(
      CredentialGroupEntity group, SlotEntity slot, boolean repeatedLeave, boolean accountCreated) {
    if (repeatedLeave
        || group.getState() != CredentialGroupState.PENDING
        || !accountCreated
        || slot == null) {
      return;
    }
    SlotEntity creator = currentCreator(group);
    if (!Objects.equals(creator.getSlotId(), slot.getSlotId())) {
      throw corrupted(
          "slot "
              + slot.getSlotId()
              + " cannot activate PENDING credential group "
              + group.getId()
              + "; creator is "
              + creator.getSlotId());
    }
  }

  private void markSlotLeft(SlotEntity slot, Instant now) {
    if (slot != null && slot.getCredentialGroupLeftAt() == null) {
      slot.setCredentialGroupLeftAt(now);
    }
  }

  private void activatePendingAfterLeave(
      CredentialGroupEntity group, SlotEntity slot, boolean repeatedLeave, boolean accountCreated) {
    if (repeatedLeave || group.getState() != CredentialGroupState.PENDING || !accountCreated) {
      return;
    }
    if (slot != null) {
      SlotCredentials requested = requestedPasswordOf(slot, group.getId());
      group.setPassword(requested.password());
    }

    group.setGroupHex(null);
    group.setState(CredentialGroupState.ACTIVE);
  }

  private GroupLock lockGroup(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      boolean allowMissingSlot) {
    GroupLocation located =
        groupRepository
            .findLocationById(credentialGroupId)
            .orElseThrow(
                () -> missingGroup(credentialGroupId, allowMissingSlot ? "leave" : "join/confirm"));
    Optional<SlotEntity> lockedSlot = slotRepository.findBySlotIdForUpdate(slotId);
    if (lockedSlot.isEmpty() && !allowMissingSlot) {
      throw corrupted(
          "slot " + slotId + " disappeared before credential group " + credentialGroupId + " join");
    }
    SlotEntity slot = lockedSlot.orElse(null);
    if (slot != null && !Objects.equals(slot.getCredentialGroupId(), credentialGroupId)) {
      throw corrupted(
          "slot "
              + slotId
              + " belongs to credential group "
              + slot.getCredentialGroupId()
              + ", not requested group "
              + credentialGroupId);
    }
    InstanceEntity instance =
        instanceRepository
            .findByCategoryAndNameForUpdate(located.getCategory(), located.getInstanceName())
            .orElseThrow(
                () -> corrupted("instance disappeared for credential group " + credentialGroupId));
    CredentialGroupEntity group =
        groupRepository
            .findByIdForUpdate(credentialGroupId)
            .orElseThrow(
                () -> missingGroup(credentialGroupId, allowMissingSlot ? "leave" : "join/confirm"));
    if (!Objects.equals(located.getCategory(), group.getCategory())
        || !Objects.equals(located.getInstanceName(), group.getInstanceName())) {
      throw corrupted(
          "credential group " + credentialGroupId + " changed instance while acquiring locks");
    }
    authorize(principal, group, instance);
    return new GroupLock(group, slot);
  }

  private void authorize(
      AuthContext.CurrentUser principal, CredentialGroupEntity group, InstanceEntity instance) {
    if (principal == null) {
      throw new ForbiddenException(
          AuthErrorCode.FORBIDDEN, "credential group requires an agent identity");
    }
    if (!EMBEDDED_AGENT.equals(principal.username())
        && !Objects.equals(principal.username(), instance.getAgentId())) {
      throw new ForbiddenException(
          AuthErrorCode.FORBIDDEN,
          "agent " + principal.username() + " does not own credential group " + group.getId());
    }
  }

  private CredentialGroupJoinResult joinPending(
      CredentialGroupEntity group, SlotEntity slot, String requestedPassword) {
    SlotEntity creator = currentCreator(group);
    if (Objects.equals(creator.getSlotId(), slot.getSlotId())) {

      group.setPassword(requestedPassword);
      log.info(
          "[credential-group] join decision=CREATE: credentialGroupId={}, slotId={}",
          group.getId(),
          slot.getSlotId());
      return new CredentialGroupJoinResult(
          CredentialGroupJoinDecision.CREATE,
          group.getUsername(),
          requestedPassword,
          null,
          List.of());
    }
    PasswordCheck check =
        checkPassword(
            group.getId(),
            requestedPasswordOf(creator, group.getId()).password(),
            requestedPassword);
    if (check == PasswordCheck.LOCKED) {
      throw locked(group);
    }
    if (check == PasswordCheck.MISMATCH) {
      throw passwordMismatch(group);
    }
    log.info(
        "[credential-group] join decision=IN_PROGRESS: credentialGroupId={}, slotId={}, creatorSlotId={}",
        group.getId(),
        slot.getSlotId(),
        creator.getSlotId());
    return inProgress(group);
  }

  private SlotEntity currentCreator(CredentialGroupEntity group) {
    List<SlotEntity> allocating =
        slotRepository.findByCredentialGroupIdAndStatusOrderByCreatedAtAscSlotIdAsc(
            group.getId(), SlotStatus.ALLOCATING);
    Optional<SlotEntity> creator =
        allocating.stream().filter(member -> member.getCredentialGroupLeftAt() == null).findFirst();
    if (creator.isEmpty()) {
      throw corrupted("PENDING credential group " + group.getId() + " has no ALLOCATING creator");
    }
    return creator.get();
  }

  private CredentialGroupJoinResult reuse(CredentialGroupEntity group) {
    if (usesGroupHex(group.getCategory())
        && (group.getGroupHex() == null || group.getGroupHex().isBlank())) {
      throw corrupted(
          "ACTIVE credential group " + group.getId() + " uses group hex but has none persisted");
    }
    List<SlotEntity> members =
        slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            group.getId(), SlotStatus.FAILED);
    List<String> names =
        members.stream()
            .filter(member -> member.getStatus() != SlotStatus.ALLOCATING)
            .map(SlotEntity::getResourceName)
            .toList();
    String hex = usesGroupHex(group.getCategory()) ? group.getGroupHex() : null;
    log.info(
        "[credential-group] join decision=REUSE: credentialGroupId={}, remainingCount={},"
            + " resourceNameCount={}",
        group.getId(),
        members.size(),
        names.size());
    return new CredentialGroupJoinResult(
        CredentialGroupJoinDecision.REUSE, group.getUsername(), group.getPassword(), hex, names);
  }

  private CredentialGroupJoinResult inProgress(CredentialGroupEntity group) {
    log.info(
        "[credential-group] join decision=IN_PROGRESS: credentialGroupId={}, state={}",
        group.getId(),
        group.getState());
    return new CredentialGroupJoinResult(
        CredentialGroupJoinDecision.IN_PROGRESS, group.getUsername(), null, null, List.of());
  }

  private PasswordCheck checkPassword(CredentialGroupEntity group, String requestedPassword) {
    return switch (checkPassword(group.getId(), group.getPassword(), requestedPassword)) {
      case MATCH -> PasswordCheck.MATCH;
      case MISMATCH -> PasswordCheck.MISMATCH;
      case LOCKED -> PasswordCheck.LOCKED;
    };
  }

  private PasswordCheck checkPassword(long groupId, String expected, String actual) {
    return switch (passwordPolicy.check(groupId, expected, actual)) {
      case OK -> PasswordCheck.MATCH;
      case MISMATCH -> PasswordCheck.MISMATCH;
      case LOCKED -> PasswordCheck.LOCKED;
    };
  }

  private SlotCredentials requestedPasswordOf(SlotEntity slot, long groupId) {
    if (slot.getSpec() == null || slot.getSpec().requestedCredentials() == null) {
      throw corrupted(
          "slot " + slot.getSlotId() + " has no requested credentials for group " + groupId);
    }
    return slot.getSpec().requestedCredentials();
  }

  private boolean usesGroupHex(String category) {
    return specModules.byCategory(category).map(SpecModule::usesGroupHex).orElse(false);
  }

  private static String requireGroupHex(String groupHex) {
    if (groupHex == null || groupHex.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "credential group confirm requires group hex for this category");
    }
    return groupHex;
  }

  private static void requirePassword(String password) {
    if (password == null || password.isBlank()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, "credential group password is required");
    }
  }

  private static void rejectWeakPassword(String password) {
    requirePassword(password);
    if (WeakPasswordBlacklist.isWeak(password)) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "requestedCredentials.password is too common (top-100 weak-password blacklist)");
    }
  }

  private static BadRequestException locked(CredentialGroupEntity group) {
    log.warn(
        "[credential-group] join rejected during failure lockout: credentialGroupId={}, username={}",
        group.getId(),
        group.getUsername());
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "credential group "
            + group.getUsername()
            + " password mismatch failure limit reached (5 failures / 5 minutes)");
  }

  private static BadRequestException passwordMismatch(CredentialGroupEntity group) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "credential group "
            + group.getUsername()
            + " already exists and password does not match (slots in the same group must share the"
            + " same credentials)");
  }

  private static RuntimeException missingGroup(long groupId, String operation) {
    if ("leave".equals(operation)) {
      return new NotFoundException(
          SystemErrorCode.RESOURCE_NOT_FOUND,
          "credential group " + groupId + " not found during leave");
    }
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "credential group " + groupId + " not found during " + operation);
  }

  private static InternalErrorException corrupted(String message) {
    return new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, message);
  }

  private enum PasswordCheck {
    MATCH,
    MISMATCH,
    LOCKED
  }

  private record GroupLock(CredentialGroupEntity group, SlotEntity slot) {}
}
