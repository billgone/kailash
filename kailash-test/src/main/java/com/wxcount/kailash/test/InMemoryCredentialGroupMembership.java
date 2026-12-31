/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

public final class InMemoryCredentialGroupMembership implements CredentialGroupMembership {

  private static final String DEFAULT_USERNAME = "u1";
  private static final String DEFAULT_GROUP_HEX = null;

  private record Group(String username, String password, String groupHex, Set<String> members) {}

  private final Map<Long, Group> groups = new ConcurrentHashMap<>();
  private final List<String> events = new ArrayList<>();
  private final ReentrantLock lock = new ReentrantLock();

  @Override
  public CredentialGroupJoinResult join(
      long credentialGroupId, String slotId, String requestedPassword) {
    lock.lock();
    try {
      Group group = groups.get(credentialGroupId);
      if (group == null) {
        group =
            new Group(
                DEFAULT_USERNAME, requestedPassword, DEFAULT_GROUP_HEX, new LinkedHashSet<>());
        groups.put(credentialGroupId, group);
        events.add("join:" + credentialGroupId + ":" + slotId + ":CREATE");
        return new CredentialGroupJoinResult(
            CredentialGroupJoinDecision.CREATE,
            group.username(),
            group.password(),
            group.groupHex(),
            List.of());
      }
      if (!group.password().equals(requestedPassword)) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID, "credential group password does not match");
      }
      boolean create = group.members().isEmpty();
      group.members().add(slotId);
      CredentialGroupJoinDecision decision =
          create ? CredentialGroupJoinDecision.CREATE : CredentialGroupJoinDecision.REUSE;
      events.add("join:" + credentialGroupId + ":" + slotId + ":" + decision);
      return new CredentialGroupJoinResult(
          decision,
          group.username(),
          group.password(),
          group.groupHex(),
          List.copyOf(group.members()));
    } finally {
      lock.unlock();
    }
  }

  @Override
  public void confirm(
      long credentialGroupId, String slotId, String actualPassword, String groupHex) {
    lock.lock();
    try {
      Group group = requiredGroup(credentialGroupId);
      group.members().add(slotId);
      groups.put(
          credentialGroupId,
          new Group(
              group.username(),
              actualPassword,
              groupHex == null ? group.groupHex() : groupHex,
              group.members()));
      events.add("confirm:" + credentialGroupId + ":" + slotId);
    } finally {
      lock.unlock();
    }
  }

  @Override
  public CredentialGroupLeaveResult leave(
      long credentialGroupId, String slotId, boolean accountCreated) {
    lock.lock();
    try {
      Group group = requiredGroup(credentialGroupId);
      group.members().remove(slotId);
      boolean last = group.members().isEmpty();
      events.add("leave:" + credentialGroupId + ":" + slotId + ":" + accountCreated + ":" + last);
      if (last) {
        groups.remove(credentialGroupId);
      }
      return new CredentialGroupLeaveResult(last, List.copyOf(group.members()));
    } finally {
      lock.unlock();
    }
  }

  public void defineGroup(
      long credentialGroupId, String username, String password, String groupHex) {
    lock.lock();
    try {
      groups.putIfAbsent(
          credentialGroupId, new Group(username, password, groupHex, new LinkedHashSet<>()));
    } finally {
      lock.unlock();
    }
  }

  public boolean hasGroup(long credentialGroupId) {
    lock.lock();
    try {
      return groups.containsKey(credentialGroupId);
    } finally {
      lock.unlock();
    }
  }

  public List<String> events() {
    lock.lock();
    try {
      return List.copyOf(events);
    } finally {
      lock.unlock();
    }
  }

  private Group requiredGroup(long credentialGroupId) {
    Group group = groups.get(credentialGroupId);
    if (group == null) {
      throw new NotFoundException(
          SlotErrorCode.SLOT_NOT_FOUND, "credential group not found: " + credentialGroupId);
    }
    return group;
  }
}
