/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UsageSummaryPage;
import com.wxcount.kailash.sdk.dto.UsageSummaryView;
import com.wxcount.kailash.sdk.dto.UsageSummaryView.CategoryDataVolume;
import com.wxcount.kailash.sdk.dto.UsageSummaryView.LatestHour;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Service
@Slf4j
public class UsageService {

  private final AuditEventRepository auditEventRepository;
  private final SnapshotRepository snapshotRepository;
  private final SlotStatsHourlyRepository hourlyRepository;
  private final UserRepository userRepository;

  private final ObjectProvider<RemoteUserDirectory> remoteUserDirectory;

  public UsageService(
      AuditEventRepository auditEventRepository,
      SnapshotRepository snapshotRepository,
      SlotStatsHourlyRepository hourlyRepository,
      UserRepository userRepository,
      ObjectProvider<RemoteUserDirectory> remoteUserDirectory) {
    this.auditEventRepository = auditEventRepository;
    this.snapshotRepository = snapshotRepository;
    this.hourlyRepository = hourlyRepository;
    this.userRepository = userRepository;
    this.remoteUserDirectory = remoteUserDirectory;
  }

  public UsageSummaryPage usageSummary(
      CurrentUser current, Instant from, Instant to, int page, int size, String ownerFilter) {
    boolean isRoot = current.role() == UserRole.ROOT;

    List<AuditEventEntity> auditRows;
    List<AuditEventEntity> auditMetricRows;
    List<SlotStatsHourlyEntity> hourlyRows;
    List<String> rowset;
    if (isRoot) {

      hourlyRows = hourlyRepository.findAll();
      auditRows = auditEventRepository.findAll(auditOwnerAttributedSpec());
      auditMetricRows =
          (from == null && to == null)
              ? auditRows
              : auditEventRepository.findAll(auditMetricsSpec(from, to));
      rowset = rootRowset(auditRows, hourlyRows, ownerFilter);
    } else {

      hourlyRows = hourlyRepository.findByOwner(current.userId());
      rowset = List.of(current.userId());
      auditRows = auditEventRepository.findAll(auditOwnerEqualsSpec(current.userId()));
      auditMetricRows = auditRows;
    }

    int total = rowset.size();
    int fromIdx = (int) Math.min((long) page * size, total);
    int toIdx = Math.min(fromIdx + size, total);
    List<String> pageOwners = rowset.subList(fromIdx, toIdx);

    Map<String, List<AuditEventEntity>> metricRowsByOwner =
        auditMetricRows.stream()
            .filter(row -> row.getOwnerUserId() != null)
            .collect(Collectors.groupingBy(AuditEventEntity::getOwnerUserId));
    Map<String, List<SlotStatsHourlyEntity>> hourlyByOwner =
        hourlyRows.stream()
            .filter(row -> row.getOwner() != null)
            .collect(Collectors.groupingBy(SlotStatsHourlyEntity::getOwner));
    Map<String, String> usernames = loadUsernames(pageOwners);

    List<UsageSummaryView> items = new ArrayList<>(pageOwners.size());
    for (String owner : pageOwners) {
      SixMetrics metrics = sixMetrics(metricRowsByOwner.getOrDefault(owner, List.of()), from, to);
      items.add(
          new UsageSummaryView(
              owner,
              usernames.get(owner),
              metrics.acquireCount(),
              metrics.acquireFailureCount(),
              metrics.releaseCount(),
              metrics.avgLifetimeMs(),
              metrics.maxLifetimeMs(),
              metrics.totalLifetimeMs(),
              snapshotRepository.countByOwner(owner),
              snapshotRepository.sumSizeByOwner(owner),
              latestHourOf(hourlyByOwner.get(owner))));
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[usage-summary] user={} root={} owners={} total={} page={} size={} ownerFilter={}",
          current.username(),
          isRoot,
          pageOwners.size(),
          total,
          page,
          size,
          ownerFilter);
    }
    return new UsageSummaryPage(items, page, size, total);
  }

  private List<String> rootRowset(
      List<AuditEventEntity> auditRows,
      List<SlotStatsHourlyEntity> hourlyRows,
      String ownerFilter) {
    SortedSet<String> owners = new TreeSet<>();
    for (AuditEventEntity row : auditRows) {
      if (row.getOwnerUserId() != null) {
        owners.add(row.getOwnerUserId());
      }
    }

    for (SnapshotEntity row : snapshotRepository.findAll(snapshotOwnerAttributedSpec())) {
      if (row.getOwner() != null) {
        owners.add(row.getOwner());
      }
    }
    for (SlotStatsHourlyEntity row : hourlyRows) {
      if (row.getOwner() != null) {
        owners.add(row.getOwner());
      }
    }
    if (ownerFilter == null || ownerFilter.isBlank()) {
      return List.copyOf(owners);
    }
    return owners.contains(ownerFilter) ? List.of(ownerFilter) : List.of();
  }

  private static SixMetrics sixMetrics(List<AuditEventEntity> rows, Instant from, Instant to) {
    long acquireCount = 0;
    long acquireFailureCount = 0;
    long releaseCount = 0;
    long totalLifetimeMs = 0;
    long maxLifetimeMs = 0;
    long lifetimeCount = 0;
    for (AuditEventEntity row : rows) {
      if (from != null && row.getOccurredAt().isBefore(from)) {
        continue;
      }
      if (to != null && row.getOccurredAt().isAfter(to)) {
        continue;
      }
      String eventType = row.getEventType();
      String outcome = row.getOutcome();
      if (AuditEventType.ACQUIRE.name().equals(eventType)) {
        if (AuditEventRecord.OUTCOME_SUCCESS.equals(outcome)) {
          acquireCount++;
        } else if (AuditEventRecord.OUTCOME_FAILURE.equals(outcome)) {
          acquireFailureCount++;
        }
      } else if (AuditEventType.RELEASE.name().equals(eventType)) {
        releaseCount++;

        if (AuditEventRecord.OUTCOME_SUCCESS.equals(outcome) && row.getSlotLifetimeMs() != null) {
          totalLifetimeMs += row.getSlotLifetimeMs();
          maxLifetimeMs = Math.max(maxLifetimeMs, row.getSlotLifetimeMs());
          lifetimeCount++;
        }
      }
    }
    return new SixMetrics(
        acquireCount,
        acquireFailureCount,
        releaseCount,
        lifetimeCount > 0 ? totalLifetimeMs / lifetimeCount : 0,
        maxLifetimeMs,
        totalLifetimeMs);
  }

  private record SixMetrics(
      long acquireCount,
      long acquireFailureCount,
      long releaseCount,
      long avgLifetimeMs,
      long maxLifetimeMs,
      long totalLifetimeMs) {}

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static LatestHour latestHourOf(List<SlotStatsHourlyEntity> rows) {
    if (rows == null || rows.isEmpty()) {
      return null;
    }
    Instant latest =
        rows.stream()
            .map(SlotStatsHourlyEntity::getHourBucket)
            .max(Comparator.naturalOrder())
            .orElseThrow();
    Map<String, List<Long>> byCategory = new LinkedHashMap<>();
    for (SlotStatsHourlyEntity row : rows) {
      if (!latest.equals(row.getHourBucket())) {
        continue;
      }
      byCategory
          .computeIfAbsent(row.getCategory(), key -> new ArrayList<>())
          .add(row.getDocCountLastSum());
    }
    List<CategoryDataVolume> categories =
        byCategory.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(Comparator.nullsFirst(Comparator.naturalOrder())))
            .map(entry -> new CategoryDataVolume(entry.getKey(), sumOrNull(entry.getValue())))
            .toList();
    return new LatestHour(latest, categories);
  }

  private static Long sumOrNull(List<Long> values) {
    if (values.stream().anyMatch(Objects::nonNull)) {
      return values.stream().filter(Objects::nonNull).mapToLong(Long::longValue).sum();
    }
    return null;
  }

  private Map<String, String> loadUsernames(List<String> ownerIds) {
    if (ownerIds.isEmpty()) {
      return Collections.emptyMap();
    }
    RemoteUserDirectory directory = remoteUserDirectory.getIfAvailable();
    if (directory != null) {
      return directory
          .current()
          .map(
              snapshot ->
                  snapshot.byIds(ownerIds).entrySet().stream()
                      .collect(
                          Collectors.toMap(
                              Map.Entry::getKey, entry -> entry.getValue().username())))
          .orElseGet(Collections::emptyMap);
    }
    return userRepository.findAllById(ownerIds).stream()
        .collect(Collectors.toMap(UserEntity::getId, UserEntity::getUsername));
  }

  private static Specification<AuditEventEntity> auditOwnerAttributedSpec() {
    return (root, query, cb) -> cb.and(cb.isNotNull(root.get("ownerUserId")));
  }

  private static Specification<AuditEventEntity> auditMetricsSpec(Instant from, Instant to) {
    return (root, query, cb) -> {
      List<Predicate> where = new ArrayList<>();
      where.add(cb.isNotNull(root.get("ownerUserId")));
      if (from != null) {
        where.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), from));
      }
      if (to != null) {
        where.add(cb.lessThanOrEqualTo(root.get("occurredAt"), to));
      }
      where.add(
          root.get("eventType")
              .in(List.of(AuditEventType.ACQUIRE.name(), AuditEventType.RELEASE.name())));
      return cb.and(where.toArray(new Predicate[0]));
    };
  }

  private static Specification<AuditEventEntity> auditOwnerEqualsSpec(String ownerUserId) {
    return (root, query, cb) -> cb.and(cb.equal(root.get("ownerUserId"), ownerUserId));
  }

  private static Specification<SnapshotEntity> snapshotOwnerAttributedSpec() {
    return (root, query, cb) -> cb.and(cb.isNotNull(root.get("owner")));
  }
}
