/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectorySnapshot;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectoryUser;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Service
@Slf4j
public class SlotQueryService {

  private final SlotRepository slotRepository;
  private final SnapshotRepository snapshotRepository;
  private final UserRepository userRepository;

  private final SpecModuleRegistry specModules;

  private final ObjectProvider<RemoteUserDirectory> remoteUserDirectory;

  public SlotQueryService(
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      UserRepository userRepository,
      SpecModuleRegistry specModules,
      ObjectProvider<RemoteUserDirectory> remoteUserDirectory) {
    this.slotRepository = slotRepository;
    this.snapshotRepository = snapshotRepository;
    this.userRepository = userRepository;
    this.specModules = specModules;
    this.remoteUserDirectory = remoteUserDirectory;
  }

  public Page<SlotView> pageSlots(SlotListQuery query, AuthContext.CurrentUser current) {
    boolean isRoot = current.role() == UserRole.ROOT;
    String sortProperty =
        toEntityField(
            SlotSortWhitelist.validateSort(query.sortField(), SlotSortWhitelist.SLOT_SORT_FIELDS));
    Specification<SlotEntity> spec =
        (root, cq, cb) -> {
          List<Predicate> where = new ArrayList<>();
          if (isRoot) {

            if (!query.ownerUsernames().isEmpty()) {
              Set<String> ownerIds = resolveOwnerIds(query.ownerUsernames());
              where.add(ownerIds.isEmpty() ? cb.disjunction() : root.get("owner").in(ownerIds));
            }
          } else {

            where.add(cb.equal(root.get("owner"), current.userId()));
          }
          if (!query.categories().isEmpty()) {
            where.add(root.get("category").in(query.categories()));
          }
          if (!query.statuses().isEmpty()) {

            where.add(
                root.get("status").in(query.statuses().stream().map(SlotStatus::valueOf).toList()));
          }
          if (!query.callerApps().isEmpty()) {
            where.add(root.get("callerApp").in(query.callerApps()));
          }
          if (!query.callerRuns().isEmpty()) {
            where.add(root.get("callerRun").in(query.callerRuns()));
          }
          if (query.q() != null && !query.q().isBlank()) {
            String like = "%" + query.q().toLowerCase(Locale.ROOT) + "%";
            where.add(
                cb.or(
                    cb.like(cb.lower(root.get("slotId")), like),
                    cb.like(cb.lower(root.get("resourceName")), like),
                    cb.like(cb.lower(root.get("callerApp")), like),
                    cb.like(cb.lower(root.get("callerRun")), like)));
          }
          return cb.and(where.toArray(Predicate[]::new));
        };
    Pageable pageable =
        PageRequest.of(
            query.page(),
            query.size(),
            Sort.by(query.sortAsc() ? Direction.ASC : Direction.DESC, sortProperty));
    Page<SlotEntity> page = slotRepository.findAll(spec, pageable);

    List<String> ownerIds =
        page.getContent().stream()
            .map(SlotEntity::getOwner)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<String, OwnerView> owners = loadOwnerViews(ownerIds);
    if (log.isDebugEnabled()) {
      log.debug(
          "[slot-query] pageSlots user={} root={} q={} total={} items={}",
          current.username(),
          isRoot,
          query.q(),
          page.getTotalElements(),
          page.getNumberOfElements());
    }
    return page.map(slot -> toView(slot, owners.get(slot.getOwner())));
  }

  private Set<String> resolveOwnerIds(List<String> usernames) {
    RemoteUserDirectory directory = remoteUserDirectory.getIfAvailable();
    if (directory == null) {
      return usernames.stream()
          .map(u -> userRepository.findByUsername(u).map(UserEntity::getId).orElse(null))
          .filter(Objects::nonNull)
          .collect(Collectors.toSet());
    }
    return directory
        .current()
        .map(
            snapshot ->
                usernames.stream()
                    .map(u -> snapshot.byUsername(u).map(DirectoryUser::id).orElse(null))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet()))
        .orElseThrow(
            () ->
                new ServiceUnavailableException(
                    KailashErrorCode.SERVICE_UNAVAILABLE,
                    "ownerUsername filter requires reverse lookup username→id via wxcount-iam user directory, directory unavailable - filter semantics cannot be faithfully enforced"));
  }

  private Map<String, OwnerView> loadOwnerViews(List<String> ownerIds) {
    if (ownerIds.isEmpty()) {
      return Collections.emptyMap();
    }
    RemoteUserDirectory directory = remoteUserDirectory.getIfAvailable();
    if (directory != null) {
      return directory
          .current()
          .map(snapshot -> ownerViewsFromSnapshot(snapshot, ownerIds))
          .orElseGet(Collections::emptyMap);
    }
    return userRepository.findAllById(ownerIds).stream()
        .collect(
            Collectors.toMap(
                UserEntity::getId,
                entity -> new OwnerView(entity.getUsername(), entity.getNickName())));
  }

  private static Map<String, OwnerView> ownerViewsFromSnapshot(
      DirectorySnapshot snapshot, List<String> ownerIds) {
    return snapshot.byIds(ownerIds).entrySet().stream()
        .collect(
            Collectors.toMap(
                Entry::getKey,
                entry ->
                    new OwnerView(entry.getValue().username(), entry.getValue().displayName())));
  }

  public Page<Snapshot> pageSnapshots(SnapshotListQuery query, AuthContext.CurrentUser current) {
    boolean isRoot = current.role() == UserRole.ROOT;
    String sortField =
        SlotSortWhitelist.validateSort(query.sortField(), SlotSortWhitelist.SNAPSHOT_SORT_FIELDS);
    Specification<SnapshotEntity> spec =
        (root, cq, cb) -> {
          List<Predicate> where = new ArrayList<>();
          if (!isRoot) {

            where.add(cb.equal(root.get("owner"), current.userId()));
          }
          if (query.slotId() != null && !query.slotId().isBlank()) {
            where.add(cb.equal(root.get("slotId"), query.slotId()));
          }
          if (query.q() != null && !query.q().isBlank()) {
            String like = "%" + query.q().toLowerCase(Locale.ROOT) + "%";
            where.add(
                cb.or(
                    cb.like(cb.lower(root.get("snapshotId")), like),
                    cb.like(cb.lower(root.get("slotId")), like)));
          }
          return cb.and(where.toArray(Predicate[]::new));
        };
    Pageable pageable =
        PageRequest.of(
            query.page(),
            query.size(),
            Sort.by(query.sortAsc() ? Direction.ASC : Direction.DESC, sortField));
    Page<Snapshot> page =
        snapshotRepository
            .findAll(spec, pageable)
            .map(
                s ->
                    new Snapshot(
                        s.getSnapshotId(),
                        s.getSlotId(),
                        s.getCreatedAt(),
                        s.isAutoDeleteOnRelease(),

                        s.getSizeBytes(),
                        s.getCategory(),
                        s.getAgentId(),
                        s.getTenantId()));
    if (log.isDebugEnabled()) {
      log.debug(
          "[slot-query] pageSnapshots user={} root={} slotId={} q={} total={} items={}",
          current.username(),
          isRoot,
          query.slotId(),
          query.q(),
          page.getTotalElements(),
          page.getNumberOfElements());
    }
    return page;
  }

  private record OwnerView(String username, String nickName) {}

  private static String toEntityField(String sortField) {
    return "ownerUsername".equals(sortField) ? "owner" : sortField;
  }

  private SlotView toView(SlotEntity slot, OwnerView owner) {
    ResourceConnection connection = slot.getConnection();
    if (connection == null) {
      if (slot.getStatus() != SlotStatus.ALLOCATING) {

        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "slot "
                + slot.getSlotId()
                + " in status "
                + slot.getStatus()
                + " has no persisted connection (data corruption)");
      }

      return new SlotView(
          slot.getSlotId(),
          slot.getCategory(),
          slot.getResourceName(),
          null,
          Collections.emptyMap(),
          slot.getCredentials(),
          slot.getStatus(),
          slot.getExpiresAt(),
          slot.getTenantId(),
          slot.getSite(),
          slot.isProvider(),
          owner == null ? null : owner.username(),
          owner == null ? null : owner.nickName(),
          slot.getCallerApp(),
          slot.getCallerRun(),
          slot.getCreatedAt());
    }
    SpecModule module =
        specModules
            .byCategory(slot.getCategory())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "no SpecModule registered for category: " + slot.getCategory()));
    return new SlotView(
        slot.getSlotId(),
        slot.getCategory(),
        slot.getResourceName(),
        connection,
        module.urlsOf(connection, slot.getCredentials()),
        slot.getCredentials(),
        slot.getStatus(),
        slot.getExpiresAt(),
        slot.getTenantId(),
        slot.getSite(),
        slot.isProvider(),
        owner == null ? null : owner.username(),
        owner == null ? null : owner.nickName(),
        slot.getCallerApp(),
        slot.getCallerRun(),
        slot.getCreatedAt());
  }
}
