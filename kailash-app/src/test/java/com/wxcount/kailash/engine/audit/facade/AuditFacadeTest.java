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
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.Granularity;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditFacadeTest {

  private final AuditQueryService queryService = mock(AuditQueryService.class);
  private final SlotService slotService = mock(SlotService.class);
  private final AuditFacade facade = new AuditFacade(queryService, slotService);

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void slotHistoryNonRootNotOwnerRejected() {
    AuthContext.set("u9", "alice", UserRole.USER);
    when(slotService.findSlot("s1")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> facade.auditSlotHistory("s1"))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("slot not found or not owned");
  }

  @Test
  void slotHistoryNonRootOwnerPasses() {
    AuthContext.set("u9", "alice", UserRole.USER);
    SlotEntity slot = new SlotEntity();
    slot.setOwner("u9");
    when(slotService.findSlot("s1")).thenReturn(Optional.of(slot));
    when(queryService.slotHistory("s1")).thenReturn(List.of());
    assertThat(facade.auditSlotHistory("s1")).isEmpty();
  }

  @Test
  void slotHistory_deletedSlot_ownerUserIdMatches_passesWithoutOperatorFallback() {
    AuthContext.set("u9", "alice-renamed", UserRole.USER);
    when(slotService.findSlot("s-del")).thenReturn(Optional.empty());
    when(queryService.acquiredByOwner("s-del", "u9")).thenReturn(true);
    when(queryService.slotHistory("s-del")).thenReturn(List.of());

    assertThat(facade.auditSlotHistory("s-del")).isEmpty();
    verify(queryService).acquiredByOwner("s-del", "u9");
    verify(queryService, never()).acquiredBy("s-del", "alice-renamed");
  }

  @Test
  void slotHistory_deletedSlot_legacyOperatorFallback_passes() {
    AuthContext.set("u9", "alice", UserRole.USER);
    when(slotService.findSlot("s-legacy")).thenReturn(Optional.empty());
    when(queryService.acquiredByOwner("s-legacy", "u9")).thenReturn(false);
    when(queryService.acquiredBy("s-legacy", "alice")).thenReturn(true);
    when(queryService.slotHistory("s-legacy")).thenReturn(List.of());

    assertThat(facade.auditSlotHistory("s-legacy")).isEmpty();
    verify(queryService).acquiredByOwner("s-legacy", "u9");
    verify(queryService).acquiredBy("s-legacy", "alice");
  }

  @Test
  void auditEventsNonRootRejected() {
    AuthContext.set("u9", "alice", UserRole.USER);
    assertThatThrownBy(
            () ->
                facade.auditEvents(
                    null, null, null, null, null, null, null, null, null, null, 0, 50, null))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("audit endpoints require ROOT");
  }

  @Test
  void purgeNonRootRejected() {
    AuthContext.set("u9", "alice", UserRole.USER);
    assertThatThrownBy(() -> facade.auditPurge(Instant.now()))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("audit endpoints require ROOT");
  }

  @Test
  void auditStatsInvalidGranularityRejectedAsBadRequest() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    assertThatThrownBy(() -> facade.auditStats("category", null, null, "WEEK"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT))
        .hasMessageContaining("granularity must be one of [HOUR, DAY], got: WEEK");
  }

  @Test
  void auditStatsGranularityParsedAndPassedThrough() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    facade.auditStats("category", null, null, "DAY");
    ArgumentCaptor<AuditStatsQuery> captor = ArgumentCaptor.forClass(AuditStatsQuery.class);
    verify(queryService).stats(captor.capture());
    assertThat(captor.getValue().granularity()).isEqualTo(Granularity.DAY);
  }

  @Test
  void auditStatsNullGranularityStaysNull() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    facade.auditStats("category", null, null, null);
    ArgumentCaptor<AuditStatsQuery> captor = ArgumentCaptor.forClass(AuditStatsQuery.class);
    verify(queryService).stats(captor.capture());
    assertThat(captor.getValue().granularity()).isNull();
  }

  @Test
  void sweepRetentionDelegatesWithoutAuth() {
    when(queryService.deleteExpired(any())).thenReturn(3L);
    assertThat(facade.sweepRetention(Instant.now())).isEqualTo(3L);
  }

  @Test
  void exportEach_paginatesAscendingAndRecordsOnce() throws Exception {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.events(any()))
        .thenReturn(pageOf(0, 500), pageOf(500, 500), pageOf(1000, 200));

    List<AuditEventView> sinked = new ArrayList<>();
    facade.exportEach(exportFilter(), sinked::add);

    assertThat(sinked).hasSize(1200);
    assertThat(sinked.get(0).id()).isEqualTo(0L);
    assertThat(sinked.get(1199).id()).isEqualTo(1199L);
    ArgumentCaptor<AuditEventQuery> captor = ArgumentCaptor.forClass(AuditEventQuery.class);
    verify(queryService, times(3)).events(captor.capture());
    assertThat(captor.getAllValues()).extracting(AuditEventQuery::page).containsExactly(0, 1, 2);
    assertThat(captor.getAllValues()).extracting(AuditEventQuery::size).containsOnly(500);
    assertThat(captor.getAllValues())
        .extracting(AuditEventQuery::sort)
        .containsOnly("occurredAt,asc");
    verify(queryService).recordExport(exportFilter(), 1200L);
  }

  @Test
  void exportEach_exactPageBoundary_extraEmptyFetchTerminates() throws Exception {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.events(any())).thenReturn(pageOf(0, 500), pageOf(500, 500), pageOf(1000, 0));

    List<AuditEventView> sinked = new ArrayList<>();
    facade.exportEach(exportFilter(), sinked::add);

    assertThat(sinked).hasSize(1000);

    ArgumentCaptor<AuditEventQuery> pages = ArgumentCaptor.forClass(AuditEventQuery.class);
    verify(queryService, times(3)).events(pages.capture());
    assertThat(pages.getAllValues())
        .satisfiesExactly(
            q -> assertThat(q.page()).isZero(),
            q -> assertThat(q.page()).isEqualTo(1),
            q -> assertThat(q.page()).isEqualTo(2));
    assertThat(pages.getAllValues())
        .allSatisfy(
            q -> {
              assertThat(q.size()).isEqualTo(500);
              assertThat(q.sort()).isEqualTo("occurredAt,asc");
            });
    verify(queryService).recordExport(exportFilter(), 1000L);
  }

  @Test
  void exportEach_nonRootRejected() {
    AuthContext.set("u9", "alice", UserRole.USER);
    assertThatThrownBy(() -> facade.exportEach(exportFilter(), v -> {}))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("audit endpoints require ROOT");
    verifyNoInteractions(queryService);
  }

  @Test
  void exportEach_sinkIoFailure_propagatesAndSkipsAuditTrail() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.events(any())).thenReturn(pageOf(0, 3));

    assertThatThrownBy(
            () ->
                facade.exportEach(
                    exportFilter(),
                    view -> {
                      throw new IOException("client gone");
                    }))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("client gone");

    verify(queryService, never()).recordExport( any(), anyLong());

  }

  @Test
  void auditEventsExport_aggregatesNdjsonViaPagination() throws Exception {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.events(any())).thenReturn(pageOf(0, 2));

    InputStream in =
        facade.auditEventsExport(null, null, null, null, null, null, null, null, null, null);
    List<String> lines;
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      lines = reader.lines().toList();
    }
    assertThat(lines).hasSize(2);
    assertThat(KailashMetaJson.mapper().readTree(lines.get(0)).get("id").asLong()).isEqualTo(0L);
    assertThat(KailashMetaJson.mapper().readTree(lines.get(1)).get("id").asLong()).isEqualTo(1L);
    verify(queryService).recordExport(exportFilter(), 2L);
  }

  private static AuditEventQuery exportFilter() {
    return new AuditEventQuery(
        null, null, null, null, null, null, null, null, null, null, 0, 0, null);
  }

  @Test
  void auditEvents_rootPassesQueryThroughUnmodified() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.events(any())).thenReturn(new AuditEventPage(List.of(), 3, 50, 0L));

    AuditEventPage page =
        facade.auditEvents(
            "s1",
            "app",
            "run",
            "redis",
            "op",
            "ACQUIRE",
            "SUCCESS",
            "API",
            Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-09-14T00:00:00Z"),
            3,
            50,
            "occurredAt,asc");

    assertThat(page.page()).isEqualTo(3);
    assertThat(page.size()).isEqualTo(50);
    ArgumentCaptor<AuditEventQuery> captor = ArgumentCaptor.forClass(AuditEventQuery.class);
    verify(queryService).events(captor.capture());
    AuditEventQuery query = captor.getValue();
    assertThat(query.slotId()).isEqualTo("s1");
    assertThat(query.callerApp()).isEqualTo("app");
    assertThat(query.callerRun()).isEqualTo("run");
    assertThat(query.category()).isEqualTo("redis");
    assertThat(query.operator()).isEqualTo("op");
    assertThat(query.eventType()).isEqualTo("ACQUIRE");
    assertThat(query.outcome()).isEqualTo("SUCCESS");
    assertThat(query.triggerSource()).isEqualTo("API");
    assertThat(query.from()).isEqualTo(Instant.parse("2026-09-01T00:00:00Z"));
    assertThat(query.to()).isEqualTo(Instant.parse("2026-09-14T00:00:00Z"));
    assertThat(query.page()).isEqualTo(3);
    assertThat(query.size()).isEqualTo(50);
    assertThat(query.sort()).isEqualTo("occurredAt,asc");
  }

  @Test
  void auditPurge_rootPassesDeleteCountThrough() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    Instant cutoff = Instant.now().minusSeconds(48 * 3600);
    when(queryService.purge(any())).thenReturn(12L);

    assertThat(facade.auditPurge(cutoff)).isEqualTo(12L);
    verify(queryService).purge(cutoff);
  }

  @Test
  void slotHistory_rootSkipsOwnershipLookup() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    when(queryService.slotHistory("s1")).thenReturn(List.of());

    assertThat(facade.auditSlotHistory("s1")).isEmpty();
    verifyNoInteractions(slotService);
  }

  @Test
  void slotHistoryNonRootOwnerMismatchRejected() {
    AuthContext.set("u9", "alice", UserRole.USER);
    SlotEntity slot = new SlotEntity();
    slot.setOwner("someone-else");
    when(slotService.findSlot("s1")).thenReturn(Optional.of(slot));

    assertThatThrownBy(() -> facade.auditSlotHistory("s1"))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("slot not found or not owned");
    verifyNoInteractions(queryService);
  }

  private static AuditEventPage pageOf(long firstId, int count) {
    List<AuditEventView> items = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      items.add(
          new AuditEventView(
              firstId + i,
              "ACQUIRE",
              Instant.parse("2026-09-14T00:00:00Z"),
              "SUCCESS",
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null));
    }
    return new AuditEventPage(items, 0, count, count);
  }
}
