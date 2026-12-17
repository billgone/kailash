/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsSampleEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SlotStatsSampleQuery;
import com.wxcount.kailash.engine.slot.service.SlotStatsService;
import com.wxcount.kailash.sdk.api.SlotStatsApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SlotStatsHourly;
import com.wxcount.kailash.sdk.dto.SlotStatsHourlyPage;
import com.wxcount.kailash.sdk.dto.SlotStatsSample;
import com.wxcount.kailash.sdk.dto.SlotStatsSamplePage;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SlotStatsFacade implements SlotStatsApi {

  private static final Duration ONE_HOUR = Duration.ofHours(1);

  private final SlotStatsService slotStatsService;
  private final SlotService slotService;

  public SlotStatsFacade(SlotStatsService slotStatsService, SlotService slotService) {
    this.slotStatsService = slotStatsService;
    this.slotService = slotService;
  }

  public List<SlotEntity> listSampleableSlots() {
    return slotStatsService.findSampleableSlots();
  }

  public ProbeResult.StatsProbe probeStats(SlotEntity slot) {
    return slotService.probeStats(slot);
  }

  @Transactional
  public void insertSample(SlotEntity slot, ProbeResult.StatsProbe stats) {
    SlotStatsSampleEntity row = new SlotStatsSampleEntity();
    row.setSlotId(slot.getSlotId());
    row.setCategory(slot.getCategory());
    row.setOwner(slot.getOwner());
    row.setTenantId(slot.getTenantId());
    row.setAgentId(slotService.agentIdOf(slot));
    row.setSampledAt(Instant.now());
    row.setDocCount(stats.docCount());
    row.setSizeBytes(stats.sizeBytes());
    row.setExtraJson(extraJson(stats.extra()));
    slotStatsService.saveSample(row);
  }

  @Transactional
  public long sweepRetention(Instant cutoff) {
    return slotStatsService.deleteExpiredBefore(cutoff);
  }

  private static String extraJson(Map<String, Object> extra) {
    if (extra == null) {
      return null;
    }
    return KailashMetaJson.mapper().writeValueAsString(extra);
  }

  @Transactional
  public boolean rollupHour(Instant hour) {
    if (!slotStatsService.claimRollupHour(hour.minus(ONE_HOUR), hour)) {
      return false;
    }
    List<SlotStatsHourlyEntity> rows = slotStatsService.aggregateHour(hour, hour.plus(ONE_HOUR));
    slotStatsService.deleteHourlyByBucket(hour);
    slotStatsService.saveHourlyRows(rows);
    return true;
  }

  public SlotStatsRollupStateEntity readRollupState() {
    return slotStatsService.readRollupState();
  }

  @Transactional
  public void initRollupState(Instant baselineHour) {
    slotStatsService.initRollupState(baselineHour);
  }

  private static final String DEFAULT_SAMPLE_SORT = "sampledAt,desc";

  private static final String DEFAULT_HOURLY_SORT = "hourBucket,desc";

  @Override
  @Transactional(readOnly = true)
  public SlotStatsSamplePage listSamples(
      String slotId,
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    ParsedSort parsed = parseSort(sort, DEFAULT_SAMPLE_SORT);
    Page<SlotStatsSample> result =
        slotStatsService.pageSamples(
            new SlotStatsSampleQuery(
                slotId,
                category == null ? List.of() : category,
                from,
                to,
                page,
                size,
                parsed.field(),
                parsed.asc(),
                owner),
            AuthContext.get());
    return toSamplePage(result);
  }

  @Override
  @Transactional(readOnly = true)
  public SlotStatsHourlyPage listHourly(
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    ParsedSort parsed = parseSort(sort, DEFAULT_HOURLY_SORT);
    Page<SlotStatsHourly> result =
        slotStatsService.pageHourly(
            new SlotStatsSampleQuery(
                null,
                category == null ? List.of() : category,
                from,
                to,
                page,
                size,
                parsed.field(),
                parsed.asc(),
                owner),
            AuthContext.get());
    return toHourlyPage(result);
  }

  private static SlotStatsSamplePage toSamplePage(Page<SlotStatsSample> result) {
    return new SlotStatsSamplePage(
        result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
  }

  private static SlotStatsHourlyPage toHourlyPage(Page<SlotStatsHourly> result) {
    return new SlotStatsHourlyPage(
        result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
  }

  private static ParsedSort parseSort(String sort, String defaultSort) {
    String raw = sort == null || sort.isBlank() ? defaultSort : sort;
    String[] parts = raw.split(",");
    if (parts.length > 2 || parts[0].isBlank()) {
      throw badArgument("sort must be 'field' or 'field,asc|desc', got: " + raw);
    }
    boolean asc = true;
    if (parts.length == 2) {
      String direction = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(direction)) {
        asc = true;
      } else if ("desc".equals(direction)) {
        asc = false;
      } else {
        throw badArgument("sort direction must be asc or desc, got: " + parts[1]);
      }
    }
    return new ParsedSort(parts[0].trim(), asc);
  }

  private record ParsedSort(String field, boolean asc) {}

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
