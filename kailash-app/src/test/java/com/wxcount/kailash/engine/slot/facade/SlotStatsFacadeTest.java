/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsSampleEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SlotStatsService;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotStatsFacadeTest {

  @Mock private SlotStatsService slotStatsService;

  @Mock private SlotService slotService;

  @InjectMocks private SlotStatsFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  private SlotEntity slot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory("postgresql");
    slot.setOwner("user-" + slotId);
    slot.setTenantId("tenant-" + slotId);
    return slot;
  }

  @Test
  void insertSample_attributionColumnsFixedFromSlotRow() {

    SlotEntity slotA = slot("slot-a");
    when(slotService.agentIdOf(slotA)).thenReturn("agent-1");
    ProbeResult.StatsProbe stats =
        new ProbeResult.StatsProbe("slot-a", 42L, "1.2gb", Map.of("tables", 3));

    facade.insertSample(slotA, stats);

    ArgumentCaptor<SlotStatsSampleEntity> captor =
        ArgumentCaptor.forClass(SlotStatsSampleEntity.class);
    verify(slotStatsService).saveSample(captor.capture());
    SlotStatsSampleEntity row = captor.getValue();
    assertThat(row.getSlotId()).isEqualTo("slot-a");
    assertThat(row.getCategory()).isEqualTo("postgresql");
    assertThat(row.getOwner()).isEqualTo("user-slot-a");
    assertThat(row.getTenantId()).isEqualTo("tenant-slot-a");
    assertThat(row.getAgentId()).isEqualTo("agent-1");
    assertThat(row.getSampledAt()).isNotNull();
    assertThat(row.getDocCount()).isEqualTo(42L);
    assertThat(row.getSizeBytes()).isEqualTo("1.2gb");
    assertThat(row.getExtraJson()).contains("\"tables\"");
  }

  @Test
  void insertSample_sentinelsStoredAsIs_neverZeroed() {

    SlotEntity slotB = slot("slot-b");
    when(slotService.agentIdOf(slotB)).thenReturn(null);
    ProbeResult.StatsProbe stats = new ProbeResult.StatsProbe("slot-b", -1L, "unknown", null);

    facade.insertSample(slotB, stats);

    ArgumentCaptor<SlotStatsSampleEntity> captor =
        ArgumentCaptor.forClass(SlotStatsSampleEntity.class);
    verify(slotStatsService).saveSample(captor.capture());
    SlotStatsSampleEntity row = captor.getValue();
    assertThat(row.getDocCount()).isEqualTo(-1L);
    assertThat(row.getSizeBytes()).isEqualTo("unknown");
    assertThat(row.getExtraJson()).isNull();
    assertThat(row.getAgentId()).isNull();
  }

  @Test
  void probeStats_delegatesToSlotService() {

    SlotEntity slotA = slot("slot-a");
    ProbeResult.StatsProbe stats = new ProbeResult.StatsProbe("slot-a", 5L, "1kb", null);
    when(slotService.probeStats(slotA)).thenReturn(stats);

    assertThat(facade.probeStats(slotA)).isSameAs(stats);
  }

  @Test
  void listSampleableSlots_delegatesToService() {

    List<SlotEntity> expected = List.of(slot("slot-a"));
    when(slotStatsService.findSampleableSlots()).thenReturn(expected);

    assertThat(facade.listSampleableSlots()).isSameAs(expected);
  }

  @Test
  void sweepRetention_delegatesWithCutoffAndReturnsCount() {

    Instant cutoff = Instant.now();
    when(slotStatsService.deleteExpiredBefore(cutoff)).thenReturn(7L);

    assertThat(facade.sweepRetention(cutoff)).isEqualTo(7L);
  }

  @Test
  void rollupHour_claimLost_skipsAllWriteLegsAndReturnsFalse() {

    Instant hour = Instant.parse("2026-11-28T07:00:00Z");
    when(slotStatsService.claimRollupHour(hour.minus(Duration.ofHours(1)), hour)).thenReturn(false);

    assertThat(facade.rollupHour(hour)).isFalse();
    verify(slotStatsService).claimRollupHour(hour.minus(Duration.ofHours(1)), hour);

    verify(slotStatsService, never()).aggregateHour(any(Instant.class), any(Instant.class));
    verify(slotStatsService, never()).deleteHourlyByBucket(any());
    verify(slotStatsService, never()).saveHourlyRows(any());

  }

  @Test
  void rollupHour_claimed_runsAggregateDeleteInsertInOrder() {

    Instant hour = Instant.parse("2026-11-28T07:00:00Z");
    when(slotStatsService.claimRollupHour(hour.minus(Duration.ofHours(1)), hour)).thenReturn(true);
    List<SlotStatsHourlyEntity> rows =
        List.of(new SlotStatsHourlyEntity(), new SlotStatsHourlyEntity());
    when(slotStatsService.aggregateHour(hour, hour.plus(Duration.ofHours(1)))).thenReturn(rows);

    boolean claimed = facade.rollupHour(hour);

    assertThat(claimed).isTrue();
    InOrder inOrder = inOrder(slotStatsService);
    inOrder.verify(slotStatsService).claimRollupHour(hour.minus(Duration.ofHours(1)), hour);
    inOrder.verify(slotStatsService).aggregateHour(hour, hour.plus(Duration.ofHours(1)));
    inOrder.verify(slotStatsService).deleteHourlyByBucket(hour);
    inOrder.verify(slotStatsService).saveHourlyRows(rows);
  }

  @Test
  void rollupHour_emptyHourStillCommitsAdvance() {

    Instant hour = Instant.parse("2026-11-28T07:00:00Z");
    when(slotStatsService.claimRollupHour(hour.minus(Duration.ofHours(1)), hour)).thenReturn(true);
    when(slotStatsService.aggregateHour(hour, hour.plus(Duration.ofHours(1))))
        .thenReturn(List.of());

    assertThat(facade.rollupHour(hour)).isTrue();
    verify(slotStatsService).deleteHourlyByBucket(hour);
    verify(slotStatsService).saveHourlyRows(List.of());
  }

  @Test
  void readRollupState_delegatesToService() {

    SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
    when(slotStatsService.readRollupState()).thenReturn(state);

    assertThat(facade.readRollupState()).isSameAs(state);
  }

  @Test
  void initRollupState_delegatesToService() {

    Instant baseline = Instant.parse("2026-11-28T06:00:00Z");

    facade.initRollupState(baseline);

    verify(slotStatsService).initRollupState(baseline);
  }
}
