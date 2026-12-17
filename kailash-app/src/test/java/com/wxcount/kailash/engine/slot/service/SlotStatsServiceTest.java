/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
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
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotStatsServiceTest {

  private static final Instant HOUR_START = Instant.parse("2026-11-28T07:00:00Z");

  private static final Instant HOUR_END = HOUR_START.plusSeconds(3600);

  @Mock private SlotRepository slotRepository;

  @Mock private SlotStatsSampleRepository sampleRepository;

  @Mock private SlotStatsHourlyRepository hourlyRepository;

  @Mock private SlotStatsRollupStateRepository rollupStateRepository;

  private SlotStatsService service;

  @BeforeEach
  void setUp() {
    service =
        new SlotStatsService(
            slotRepository, sampleRepository, hourlyRepository, rollupStateRepository);
  }

  private SlotStatsSampleEntity sample(
      String slotId,
      String owner,
      String tenantId,
      String agentId,
      String category,
      int minute,
      long docCount) {
    SlotStatsSampleEntity row = new SlotStatsSampleEntity();
    row.setSlotId(slotId);
    row.setOwner(owner);
    row.setTenantId(tenantId);
    row.setAgentId(agentId);
    row.setCategory(category);
    row.setSampledAt(HOUR_START.plusSeconds(minute * 60L));
    row.setDocCount(docCount);
    return row;
  }

  @Test
  void findSampleableSlots_whitelistQueriesOnlyAllocatedAndProvisioned() {

    when(slotRepository.findByStatusIn(anyCollection())).thenReturn(List.of());

    service.findSampleableSlots();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Collection<SlotStatus>> captor = ArgumentCaptor.forClass(Collection.class);
    verify(slotRepository).findByStatusIn(captor.capture());
    assertThat(captor.getValue())
        .containsExactlyInAnyOrder(SlotStatus.ALLOCATED, SlotStatus.PROVISIONED)
        .doesNotContain(
            SlotStatus.ALLOCATING,
            SlotStatus.PROVISIONING,
            SlotStatus.RELEASING,
            SlotStatus.SNAPSHOTTING,
            SlotStatus.RESTORING,
            SlotStatus.FAILED);
  }

  @Test
  void findSampleableSlots_returnsQueriedRows() {

    SlotEntity row = new SlotEntity();
    when(slotRepository.findByStatusIn(anyCollection())).thenReturn(List.of(row));

    assertThat(service.findSampleableSlots()).containsExactly(row);
  }

  @Test
  void saveSample_delegatesToRepository() {

    SlotStatsSampleEntity row = new SlotStatsSampleEntity();

    service.saveSample(row);

    verify(sampleRepository).save(row);
  }

  @Test
  void deleteExpiredBefore_delegatesWithCutoffAndReturnsCount() {

    Instant cutoff = Instant.now();
    when(sampleRepository.deleteBySampledAtBefore(cutoff)).thenReturn(3L);

    assertThat(service.deleteExpiredBefore(cutoff)).isEqualTo(3L);
  }

  @Test
  void aggregateHour_queriesHalfOpenWindow() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(new ArrayList<>());

    service.aggregateHour(HOUR_START, HOUR_END);

    verify(sampleRepository)
        .findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END);
  }

  @Test
  void aggregateHour_twoSlotsSameGroup_countsDistinctSlotsAndRowsLastSumAndMax() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 10, 20L),
                    sample("slot-b", "u1", "t1", "a1", "postgresql", 7, 5L),
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 5, 10L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows).hasSize(1);
    SlotStatsHourlyEntity row = rows.get(0);
    assertThat(row.getHourBucket()).isEqualTo(HOUR_START);
    assertThat(row.getOwner()).isEqualTo("u1");
    assertThat(row.getTenantId()).isEqualTo("t1");
    assertThat(row.getAgentId()).isEqualTo("a1");
    assertThat(row.getCategory()).isEqualTo("postgresql");
    assertThat(row.getSlotCount()).isEqualTo(2L);
    assertThat(row.getSampleCount()).isEqualTo(3L);
    assertThat(row.getDocCountLastSum()).isEqualTo(25L);
    assertThat(row.getDocCountMax()).isEqualTo(20L);
  }

  @Test
  void aggregateHour_maxIsAcrossAllValidSamples_notOnlyLast() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 5, 30L),
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 10, 10L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows.get(0).getDocCountLastSum()).isEqualTo(10L);
    assertThat(rows.get(0).getDocCountMax()).isEqualTo(30L);
  }

  @Test
  void aggregateHour_sentinelExcluded_lastSentinelFallsBack_allSentinelSlotNotCounted() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 5, 10L),
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 20, -1L),
                    sample("slot-b", "u1", "t1", "a1", "postgresql", 8, -1L),
                    sample("slot-b", "u1", "t1", "a1", "postgresql", 9, -1L),
                    sample("slot-c", "u1", "t1", "a1", "postgresql", 12, 7L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).getSlotCount()).isEqualTo(3L);
    assertThat(rows.get(0).getSampleCount()).isEqualTo(5L);
    assertThat(rows.get(0).getDocCountLastSum()).isEqualTo(17L);
    assertThat(rows.get(0).getDocCountMax()).isEqualTo(10L);
  }

  @Test
  void aggregateHour_allGroupInvalid_fallsNullNotZero() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 5, -1L),
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 10, -1L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).getDocCountLastSum()).isNull();
    assertThat(rows.get(0).getDocCountMax()).isNull();
    assertThat(rows.get(0).getSlotCount()).isEqualTo(1L);
    assertThat(rows.get(0).getSampleCount()).isEqualTo(2L);
  }

  @Test
  void aggregateHour_nullGroupComponentsGroupTogether() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", null, null, "redis", 5, 1L),
                    sample("slot-b", "u1", null, null, "redis", 6, 2L),
                    sample("slot-c", "u1", null, "a1", "redis", 7, 3L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows).hasSize(2);
    SlotStatsHourlyEntity nullKeyRow =
        rows.stream().filter(r -> r.getAgentId() == null).findFirst().orElseThrow();
    assertThat(nullKeyRow.getTenantId()).isNull();
    assertThat(nullKeyRow.getSlotCount()).isEqualTo(2L);
    assertThat(nullKeyRow.getSampleCount()).isEqualTo(2L);
    assertThat(nullKeyRow.getDocCountLastSum()).isEqualTo(3L);
    SlotStatsHourlyEntity agentRow =
        rows.stream().filter(r -> "a1".equals(r.getAgentId())).findFirst().orElseThrow();
    assertThat(agentRow.getSlotCount()).isEqualTo(1L);
    assertThat(agentRow.getDocCountLastSum()).isEqualTo(3L);
  }

  @Test
  void aggregateHour_differentOwnersAreSeparateGroups() {

    when(sampleRepository.findBySampledAtGreaterThanEqualAndSampledAtLessThan(HOUR_START, HOUR_END))
        .thenReturn(
            new ArrayList<>(
                List.of(
                    sample("slot-a", "u1", "t1", "a1", "postgresql", 5, 1L),
                    sample("slot-b", "u2", "t2", "a2", "postgresql", 6, 2L))));

    List<SlotStatsHourlyEntity> rows = service.aggregateHour(HOUR_START, HOUR_END);

    assertThat(rows).hasSize(2);
    assertThat(rows).allMatch(r -> r.getHourBucket().equals(HOUR_START));
    assertThat(rows)
        .extracting(SlotStatsHourlyEntity::getOwner)
        .containsExactlyInAnyOrder("u1", "u2");
  }

  @Test
  void claimRollupHour_returnsTrueWhenRowUpdated() {

    Instant prev = HOUR_START;
    Instant hour = HOUR_END;
    when(rollupStateRepository.claimHour(1L, prev, hour)).thenReturn(1);

    assertThat(service.claimRollupHour(prev, hour)).isTrue();
  }

  @Test
  void claimRollupHour_returnsFalseWhenNoRowMatched() {

    Instant prev = HOUR_START;
    Instant hour = HOUR_END;
    when(rollupStateRepository.claimHour(1L, prev, hour)).thenReturn(0);

    assertThat(service.claimRollupHour(prev, hour)).isFalse();
  }

  @Test
  void readRollupState_absentReturnsNull() {

    when(rollupStateRepository.findById(1L)).thenReturn(java.util.Optional.empty());

    assertThat(service.readRollupState()).isNull();
  }

  @Test
  void readRollupState_presentReturnsRow() {

    SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
    when(rollupStateRepository.findById(1L)).thenReturn(java.util.Optional.of(state));

    assertThat(service.readRollupState()).isSameAs(state);
  }

  @Test
  void initRollupState_savesSingleRowWithIdOneAndBaseline() {

    service.initRollupState(HOUR_START);

    ArgumentCaptor<SlotStatsRollupStateEntity> captor =
        ArgumentCaptor.forClass(SlotStatsRollupStateEntity.class);
    verify(rollupStateRepository).save(captor.capture());
    assertThat(captor.getValue().getId()).isEqualTo(1L);
    assertThat(captor.getValue().getLastAttemptedHour()).isEqualTo(HOUR_START);
  }

  @Test
  void deleteHourlyByBucket_delegatesToRepository() {

    service.deleteHourlyByBucket(HOUR_START);

    verify(hourlyRepository).deleteByHourBucket(HOUR_START);
  }

  @Test
  void saveHourlyRows_delegatesToRepositorySaveAll() {

    List<SlotStatsHourlyEntity> rows = List.of(new SlotStatsHourlyEntity());

    service.saveHourlyRows(rows);

    verify(hourlyRepository).saveAll(rows);
  }

  private static final AuthContext.CurrentUser USER_ALICE =
      new AuthContext.CurrentUser("user-alice-id", "alice", UserRole.USER, null);

  @Test
  void pageSamples_rejectsSortFieldOutsideWhitelist() {

    SlotStatsSampleQuery query =
        new SlotStatsSampleQuery(null, List.of(), null, null, 0, 20, "extraJson", true, null);

    assertThatThrownBy(() -> service.pageSamples(query, USER_ALICE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("sort field");
  }

  @Test
  void pageHourly_rejectsSortFieldOutsideWhitelist() {

    SlotStatsSampleQuery query =
        new SlotStatsSampleQuery(null, List.of(), null, null, 0, 20, "slotId", true, null);

    assertThatThrownBy(() -> service.pageHourly(query, USER_ALICE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("sort field");
  }

  @Test
  void pageSamples_sortAppendsSameDirectionIdTiebreakerAndPassesPaging() {

    when(sampleRepository.findAll(
            any(org.springframework.data.jpa.domain.Specification.class), any(Pageable.class)))
        .thenReturn(Page.empty());
    SlotStatsSampleQuery query =
        new SlotStatsSampleQuery(null, List.of(), null, null, 2, 5, "sampledAt", false, null);

    service.pageSamples(query, USER_ALICE);

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(sampleRepository)
        .findAll(any(org.springframework.data.jpa.domain.Specification.class), pageable.capture());
    assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
    assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    assertThat(pageable.getValue().getSort())
        .isEqualTo(Sort.by(Direction.DESC, "sampledAt").and(Sort.by(Direction.DESC, "id")));
  }

  @Test
  void pageHourly_sortAppendsSameDirectionIdTiebreaker() {

    when(hourlyRepository.findAll(
            any(org.springframework.data.jpa.domain.Specification.class), any(Pageable.class)))
        .thenReturn(Page.empty());
    SlotStatsSampleQuery query =
        new SlotStatsSampleQuery(null, List.of(), null, null, 0, 20, "hourBucket", true, null);

    service.pageHourly(query, USER_ALICE);

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(hourlyRepository)
        .findAll(any(org.springframework.data.jpa.domain.Specification.class), pageable.capture());
    assertThat(pageable.getValue().getSort())
        .isEqualTo(Sort.by(Direction.ASC, "hourBucket").and(Sort.by(Direction.ASC, "id")));
  }
}
