/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.engine.audit.service.AuditEventQuery;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditStatsQuery;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.api.AuditApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import com.wxcount.kailash.sdk.dto.audit.Granularity;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Component
public class AuditFacade implements AuditApi {

  private static final int EXPORT_PAGE_SIZE = 500;

  private static final String EXPORT_SORT = "occurredAt,asc";

  private final AuditQueryService queryService;
  private final SlotService slotService;

  public AuditFacade(AuditQueryService queryService, SlotService slotService) {
    this.queryService = queryService;
    this.slotService = slotService;
  }

  public void validateEventFilters(
      String category, String eventType, String outcome, String triggerSource) {
    AuditQueryService.parseCsvFilter(category, "category");
    AuditQueryService.requireEnumValues(eventType, AuditEventType.class, "eventType");
    AuditQueryService.requireOutcomes(outcome);
    AuditQueryService.requireEnumValues(triggerSource, TriggerSource.class, "triggerSource");
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  @Override
  @Transactional(readOnly = true)
  public AuditEventPage auditEvents(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort) {
    requireRoot();
    return queryService.events(
        new AuditEventQuery(
            slotId,
            callerApp,
            callerRun,
            category,
            operator,
            eventType,
            outcome,
            triggerSource,
            from,
            to,
            page,
            size,
            sort));
  }

  @Override
  @Transactional(readOnly = true)
  public List<AuditEventView> auditSlotHistory(String slotId) {
    requireRootOrSlotOwner(slotId);
    return queryService.slotHistory(slotId);
  }

  @Override
  @Transactional(readOnly = true)
  public AuditStatsResult auditStats(String groupBy, Instant from, Instant to, String granularity) {
    requireRoot();
    Granularity granular = requireEnumValue(granularity, Granularity.class, "granularity");
    return queryService.stats(new AuditStatsQuery(groupBy, from, to, granular));
  }

  @Override
  @Transactional
  public long auditPurge(Instant before) {
    requireRoot();
    return queryService.purge(before);
  }

  public void exportEach(AuditEventQuery filter, AuditViewSink sink) throws IOException {
    requireRoot();
    long exported = iterate(filter, sink);
    queryService.recordExport(filter, exported);
  }

  private long iterate(AuditEventQuery filter, AuditViewSink sink) throws IOException {
    int page = 0;
    long exported = 0;
    List<AuditEventView> batch;
    do {
      batch = queryService.events(atPage(filter, page)).items();
      for (AuditEventView view : batch) {
        sink.accept(view);
      }
      exported += batch.size();
      page++;
    } while (batch.size() == EXPORT_PAGE_SIZE);
    return exported;
  }

  private long iterate(AuditEventQuery filter, Consumer<AuditEventView> sink) {
    int page = 0;
    long exported = 0;
    List<AuditEventView> batch;
    do {
      batch = queryService.events(atPage(filter, page)).items();
      batch.forEach(sink);
      exported += batch.size();
      page++;
    } while (batch.size() == EXPORT_PAGE_SIZE);
    return exported;
  }

  private static AuditEventQuery atPage(AuditEventQuery filter, int page) {
    return new AuditEventQuery(
        filter.slotId(),
        filter.callerApp(),
        filter.callerRun(),
        filter.category(),
        filter.operator(),
        filter.eventType(),
        filter.outcome(),
        filter.triggerSource(),
        filter.from(),
        filter.to(),
        page,
        EXPORT_PAGE_SIZE,
        EXPORT_SORT);
  }

  @FunctionalInterface
  public interface AuditViewSink {

    void accept(AuditEventView view) throws IOException;
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  @Override
  @Transactional(readOnly = true)
  public InputStream auditEventsExport(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to) {
    requireRoot();
    AuditEventQuery filter =
        new AuditEventQuery(
            slotId,
            callerApp,
            callerRun,
            category,
            operator,
            eventType,
            outcome,
            triggerSource,
            from,
            to,
            0,
            0,
            null);
    ObjectMapper mapper = KailashMetaJson.mapper();
    StringBuilder sb = new StringBuilder();

    long exported =
        iterate(
            filter,
            (Consumer<AuditEventView>)
                view -> sb.append(mapper.writeValueAsString(view)).append('\n'));
    queryService.recordExport(filter, exported);

    return new ByteArrayInputStream(sb.toString().getBytes(StandardCharsets.UTF_8));
  }

  @Transactional
  public long sweepRetention(Instant cutoff) {
    return queryService.deleteExpired(cutoff);
  }

  private static void requireRoot() {
    if (AuthContext.get().role() != UserRole.ROOT) {
      throw new ForbiddenException(AuthErrorCode.FORBIDDEN, "audit endpoints require ROOT");
    }
  }

  private static <E extends Enum<E>> E requireEnumValue(
      String value, Class<E> type, String paramName) {
    if (value == null) {
      return null;
    }
    try {
      return Enum.valueOf(type, value);
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          paramName
              + " must be one of "
              + Arrays.toString(type.getEnumConstants())
              + ", got: "
              + value,
          e);
    }
  }

  private void requireRootOrSlotOwner(String slotId) {
    AuthContext.CurrentUser current = AuthContext.get();
    if (current.role() == UserRole.ROOT) {
      return;
    }
    SlotEntity slot = slotService.findSlot(slotId).orElse(null);
    if (slot == null
        ? (queryService.acquiredByOwner(slotId, current.userId())

            || queryService.acquiredBy(slotId, current.username()))
        : current.userId().equals(slot.getOwner())) {
      return;
    }
    throw new ForbiddenException(AuthErrorCode.FORBIDDEN, "slot not found or not owned");
  }
}
