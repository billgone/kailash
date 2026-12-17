/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyRepository;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateRepository;
import com.wxcount.kailash.engine.slot.repository.SlotStatsSampleEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsSampleRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotStatsHourly;
import com.wxcount.kailash.sdk.dto.SlotStatsSample;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Component
@Slf4j
public class SlotStatsService {

  static final Set<SlotStatus> SAMPLE_STATUSES =
      Set.of(SlotStatus.ALLOCATED, SlotStatus.PROVISIONED);

  static final long ROLLUP_STATE_ID = 1L;

  private final SlotRepository slotRepository;
  private final SlotStatsSampleRepository sampleRepository;
  private final SlotStatsHourlyRepository hourlyRepository;
  private final SlotStatsRollupStateRepository rollupStateRepository;

  public SlotStatsService(
      SlotRepository slotRepository,
      SlotStatsSampleRepository sampleRepository,
      SlotStatsHourlyRepository hourlyRepository,
      SlotStatsRollupStateRepository rollupStateRepository) {
    this.slotRepository = slotRepository;
    this.sampleRepository = sampleRepository;
    this.hourlyRepository = hourlyRepository;
    this.rollupStateRepository = rollupStateRepository;
  }

  public List<SlotEntity> findSampleableSlots() {
    return slotRepository.findByStatusIn(SAMPLE_STATUSES);
  }

  public void saveSample(SlotStatsSampleEntity row) {
    sampleRepository.save(row);
  }

  public long deleteExpiredBefore(Instant cutoff) {
    return sampleRepository.deleteBySampledAtBefore(cutoff);
  }

  public List<SlotStatsHourlyEntity> aggregateHour(Instant hourStart, Instant hourEnd) {
    List<SlotStatsSampleEntity> samples =
        new ArrayList<>(
            sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(
                hourStart, hourEnd));
    samples.sort(
        Comparator.comparing(SlotStatsSampleEntity::getSampledAt)
            .thenComparing(
                SlotStatsSampleEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())));

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<HourGroupKey, List<SlotStatsSampleEntity>> groups = new LinkedHashMap<>();
    for (SlotStatsSampleEntity row : samples) {
      groups.computeIfAbsent(HourGroupKey.of(row), key -> new ArrayList<>()).add(row);
    }

    List<SlotStatsHourlyEntity> rows = new ArrayList<>(groups.size());
    for (Map.Entry<HourGroupKey, List<SlotStatsSampleEntity>> entry : groups.entrySet()) {
      rows.add(buildHourlyRow(hourStart, entry.getKey(), entry.getValue()));
    }
    return rows;
  }

  public boolean claimRollupHour(Instant prevHour, Instant hour) {
    return rollupStateRepository.claimHour(ROLLUP_STATE_ID, prevHour, hour) > 0;
  }

  public SlotStatsRollupStateEntity readRollupState() {
    return rollupStateRepository.findById(ROLLUP_STATE_ID).orElse(null);
  }

  public void initRollupState(Instant baselineHour) {
    SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
    state.setId(ROLLUP_STATE_ID);
    state.setLastAttemptedHour(baselineHour);
    rollupStateRepository.save(state);
  }

  public long deleteHourlyByBucket(Instant hourBucket) {
    return hourlyRepository.deleteByHourBucket(hourBucket);
  }

  public void saveHourlyRows(List<SlotStatsHourlyEntity> rows) {
    hourlyRepository.saveAll(rows);
  }

  public Page<SlotStatsSample> pageSamples(
      SlotStatsSampleQuery query, AuthContext.CurrentUser current) {
    boolean isRoot = current.role() == UserRole.ROOT;
    String sortField =
        SlotSortWhitelist.validateSort(
            query.sortField(), SlotSortWhitelist.SLOT_STATS_SAMPLE_SORT_FIELDS);
    Specification<SlotStatsSampleEntity> spec =
        (root, cq, cb) -> {
          List<Predicate> where = new ArrayList<>();
          if (isRoot) {

            if (query.owner() != null && !query.owner().isBlank()) {
              where.add(cb.equal(root.get("owner"), query.owner()));
            }
          } else {

            where.add(cb.equal(root.get("owner"), current.userId()));
          }
          if (query.slotId() != null && !query.slotId().isBlank()) {

            where.add(cb.equal(root.get("slotId"), query.slotId()));
          }
          if (!query.categories().isEmpty()) {
            where.add(root.get("category").in(query.categories()));
          }
          if (query.from() != null) {
            where.add(cb.greaterThanOrEqualTo(root.get("sampledAt"), query.from()));
          }
          if (query.to() != null) {
            where.add(cb.lessThanOrEqualTo(root.get("sampledAt"), query.to()));
          }
          return cb.and(where.toArray(Predicate[]::new));
        };
    Page<SlotStatsSample> page =
        sampleRepository
            .findAll(spec, pageableOf(query, sortField))
            .map(SlotStatsService::toSampleView);
    if (log.isDebugEnabled()) {
      log.debug(
          "[slot-stats] pageSamples user={} root={} slotId={} categories={} total={} items={}",
          current.username(),
          isRoot,
          query.slotId(),
          query.categories(),
          page.getTotalElements(),
          page.getNumberOfElements());
    }
    return page;
  }

  public Page<SlotStatsHourly> pageHourly(
      SlotStatsSampleQuery query, AuthContext.CurrentUser current) {
    boolean isRoot = current.role() == UserRole.ROOT;
    String sortField =
        SlotSortWhitelist.validateSort(
            query.sortField(), SlotSortWhitelist.SLOT_STATS_HOURLY_SORT_FIELDS);
    Specification<SlotStatsHourlyEntity> spec =
        (root, cq, cb) -> {
          List<Predicate> where = new ArrayList<>();
          if (isRoot) {

            if (query.owner() != null && !query.owner().isBlank()) {
              where.add(cb.equal(root.get("owner"), query.owner()));
            }
          } else {

            where.add(cb.equal(root.get("owner"), current.userId()));
          }
          if (!query.categories().isEmpty()) {
            where.add(root.get("category").in(query.categories()));
          }
          if (query.from() != null) {
            where.add(cb.greaterThanOrEqualTo(root.get("hourBucket"), query.from()));
          }
          if (query.to() != null) {
            where.add(cb.lessThanOrEqualTo(root.get("hourBucket"), query.to()));
          }
          return cb.and(where.toArray(Predicate[]::new));
        };
    Page<SlotStatsHourly> page =
        hourlyRepository
            .findAll(spec, pageableOf(query, sortField))
            .map(SlotStatsService::toHourlyView);
    if (log.isDebugEnabled()) {
      log.debug(
          "[slot-stats] pageHourly user={} root={} categories={} total={} items={}",
          current.username(),
          isRoot,
          query.categories(),
          page.getTotalElements(),
          page.getNumberOfElements());
    }
    return page;
  }

  private static Pageable pageableOf(SlotStatsSampleQuery query, String sortField) {
    Direction direction = query.sortAsc() ? Direction.ASC : Direction.DESC;
    return PageRequest.of(
        query.page(), query.size(), Sort.by(direction, sortField).and(Sort.by(direction, "id")));
  }

  private static SlotStatsSample toSampleView(SlotStatsSampleEntity entity) {
    JsonNode extra = null;
    if (entity.getExtraJson() != null) {
      try {
        extra = KailashMetaJson.mapper().readTree(entity.getExtraJson());
      } catch (JacksonException e) {
        throw new InternalErrorException(
            SystemErrorCode.JSON_PARSE_ERROR,
            "corrupt extra json in ka_slot_stats_sample, id=" + entity.getId(),
            e);
      }
    }
    return new SlotStatsSample(
        entity.getSlotId(),
        entity.getCategory(),
        entity.getOwner(),
        entity.getTenantId(),
        entity.getAgentId(),
        entity.getSampledAt(),
        entity.getDocCount(),
        entity.getSizeBytes(),
        extra);
  }

  private static SlotStatsHourly toHourlyView(SlotStatsHourlyEntity entity) {
    return new SlotStatsHourly(
        entity.getHourBucket(),
        entity.getOwner(),
        entity.getTenantId(),
        entity.getAgentId(),
        entity.getCategory(),
        entity.getSlotCount(),
        entity.getSampleCount(),
        entity.getDocCountLastSum(),
        entity.getDocCountMax());
  }

  private static SlotStatsHourlyEntity buildHourlyRow(
      Instant hourStart, HourGroupKey key, List<SlotStatsSampleEntity> samples) {
    SlotStatsHourlyEntity row = new SlotStatsHourlyEntity();
    row.setHourBucket(hourStart);
    row.setOwner(key.owner());
    row.setTenantId(key.tenantId());
    row.setAgentId(key.agentId());
    row.setCategory(key.category());

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<String, Long> lastValidBySlot = new LinkedHashMap<>();
    boolean anyValid = false;
    long max = Long.MIN_VALUE;
    for (SlotStatsSampleEntity sample : samples) {
      Long docCount = sample.getDocCount();
      if (docCount == null || docCount < 0) {
        continue;
      }
      lastValidBySlot.put(sample.getSlotId(), docCount);
      anyValid = true;
      max = Math.max(max, docCount);
    }
    row.setSlotCount(samples.stream().map(SlotStatsSampleEntity::getSlotId).distinct().count());
    row.setSampleCount((long) samples.size());
    row.setDocCountLastSum(
        anyValid ? lastValidBySlot.values().stream().mapToLong(Long::longValue).sum() : null);
    row.setDocCountMax(anyValid ? max : null);
    return row;
  }

  private record HourGroupKey(String owner, String tenantId, String agentId, String category) {

    static HourGroupKey of(SlotStatsSampleEntity row) {
      return new HourGroupKey(
          row.getOwner(), row.getTenantId(), row.getAgentId(), row.getCategory());
    }
  }
}
