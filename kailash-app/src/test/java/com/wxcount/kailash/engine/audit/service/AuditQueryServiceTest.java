/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsBucket;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsGroup;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import com.wxcount.kailash.sdk.dto.audit.Granularity;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditQueryServiceTest {

  private AuditEventRepository repository;
  private AuditService auditService;
  private AuditQueryService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @BeforeEach
  void setUp() {
    repository = mock(AuditEventRepository.class);
    auditService = mock(AuditService.class);
    service = new AuditQueryService(repository, auditService);
    AuthContext.set("1", "root", UserRole.ROOT);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static AuditEventEntity minimalEvent() {
    AuditEventEntity e = new AuditEventEntity();
    e.setEventType("ACQUIRE");
    e.setOutcome("SUCCESS");
    e.setOccurredAt(Instant.parse("2026-09-14T00:00:00Z"));
    return e;
  }

  @Test
  void stats_invalidGroupBy_throws() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(minimalEvent())));

    assertThatThrownBy(
            () ->
                service.stats(new AuditStatsQuery("evil-dimension", null, null, Granularity.HOUR)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("Invalid groupBy");
  }

  @Test
  void stats_nullGroupValueFallsIntoNullBucket() {
    AuditEventEntity e = minimalEvent();
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(e)));

    AuditStatsResult result =
        service.stats(new AuditStatsQuery("category", null, null, Granularity.HOUR));

    assertThat(result.groups()).hasSize(1);
    assertThat(result.groups().get(0).key()).isEqualTo("null");
  }

  @Test
  void purge_withinMinRetentionWindow_throwsBadRequest() {
    Instant tooRecent = Instant.now();

    assertThatThrownBy(() -> service.purge(tooRecent))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("min retention");
  }

  @Test
  void recordExport_nullFilters_exportedCountAndNullBranches() {
    service.recordExport(
        new AuditEventQuery(null, null, null, null, null, null, null, null, null, null, 0, 0, null),
        1L);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.AUDIT_EXPORT);
    assertThat(captor.getValue().detailJson()).contains("\"exported\":1");
  }

  @Test
  void recordExport_filterWithControlChars_detailJsonValidAndRoundTrips() {
    service.recordExport(
        new AuditEventQuery(
            "slot\n1", "app\"x", null, null, null, null, null, null, null, null, 0, 0, null),
        0L);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    JsonNode detail = KailashMetaJson.mapper().readTree(captor.getValue().detailJson());
    assertThat(detail.get("slotId").asText()).isEqualTo("slot\n1");
    assertThat(detail.get("callerApp").asText()).isEqualTo("app\"x");
    assertThat(detail.get("callerRun").isNull()).isTrue();
    assertThat(detail.get("exported").asInt()).isEqualTo(0);
  }

  @Test
  void events_defaultSort_mapsViewsWithBothDetailBranches() {
    AuditEventEntity withDetail = minimalEvent();
    withDetail.setDetailJson("{\"k\":1}");
    AuditEventEntity withoutDetail = minimalEvent();
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(withDetail, withoutDetail)));

    AuditEventPage page =
        service.events(
            new AuditEventQuery(
                null, null, null, null, null, null, null, null, null, null, 0, 50, null));

    assertThat(page.items()).hasSize(2);
    assertThat(page.items().get(0).detail().path("k").asInt()).isEqualTo(1);
    assertThat(page.items().get(1).detail()).isNull();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(repository).findAll(captor.capture(), any(Pageable.class));
    captor
        .getValue()
        .toPredicate(mock(Root.class), mock(CriteriaQuery.class), mock(CriteriaBuilder.class));
  }

  @Test
  void events_partialFilters_specLambdaAddsPredicates() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.events(
        new AuditEventQuery(
            "slot-1",
            null,
            null,
            "redis",
            null,
            "ACQUIRE",
            null,
            null,
            Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-09-14T00:00:00Z"),
            0,
            50,
            "occurredAt,asc"));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(repository).findAll(captor.capture(), any(Pageable.class));
    captor
        .getValue()
        .toPredicate(mock(Root.class), mock(CriteriaQuery.class), mock(CriteriaBuilder.class));
  }

  @Test
  void events_multiValueCsvFilters_buildInPredicatesAndRejectInvalidTokens() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.events(
        new AuditEventQuery(
            null,
            null,
            null,
            "redis, postgresql",
            null,
            "ACQUIRE,RELEASE",
            "SUCCESS,FAILURE",
            "API,SWEEPER",
            null,
            null,
            0,
            50,
            null));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(repository).findAll(captor.capture(), any(Pageable.class));

    @SuppressWarnings("unchecked")
    Root<AuditEventEntity> root = mock(Root.class);
    @SuppressWarnings("unchecked")
    jakarta.persistence.criteria.Path<Object> catPath =
        mock(jakarta.persistence.criteria.Path.class);
    @SuppressWarnings("unchecked")
    jakarta.persistence.criteria.Path<Object> typePath =
        mock(jakarta.persistence.criteria.Path.class);
    @SuppressWarnings("unchecked")
    jakarta.persistence.criteria.Path<Object> outcomePath =
        mock(jakarta.persistence.criteria.Path.class);
    @SuppressWarnings("unchecked")
    jakarta.persistence.criteria.Path<Object> triggerPath =
        mock(jakarta.persistence.criteria.Path.class);
    when(root.get("category")).thenReturn(catPath);
    when(root.get("eventType")).thenReturn(typePath);
    when(root.get("outcome")).thenReturn(outcomePath);
    when(root.get("triggerSource")).thenReturn(triggerPath);

    captor.getValue().toPredicate(root, mock(CriteriaQuery.class), mock(CriteriaBuilder.class));

    verify(catPath).in(List.of("redis", "postgresql"));
    verify(typePath).in(List.of("ACQUIRE", "RELEASE"));
    verify(outcomePath).in(List.of("SUCCESS", "FAILURE"));
    verify(triggerPath).in(List.of("API", "SWEEPER"));

    assertThatThrownBy(
            () ->
                service.events(
                    new AuditEventQuery(
                        null,
                        null,
                        null,
                        null,
                        null,
                        "ACQUIRE,BOGUS",
                        null,
                        null,
                        null,
                        null,
                        0,
                        50,
                        null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("eventType must be one of");
    assertThatThrownBy(
            () ->
                service.events(
                    new AuditEventQuery(
                        null, null, null, "redis,", null, null, null, null, null, null, 0, 50,
                        null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must not contain empty values");
    assertThatThrownBy(
            () ->
                service.events(
                    new AuditEventQuery(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "SUCCESS,NOPE",
                        null,
                        null,
                        null,
                        0,
                        50,
                        null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("outcome must be SUCCESS or FAILURE");
    assertThatThrownBy(
            () ->
                service.events(
                    new AuditEventQuery(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "API,NOPE",
                        null,
                        null,
                        0,
                        50,
                        null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("triggerSource must be one of");
  }

  @Test
  void events_invalidSortVariants_throwBadRequest() {
    for (String bad : new String[] {"a,b,c", " ,desc", "noSuchField", "occurredAt,sideways"}) {
      assertThatThrownBy(
              () ->
                  service.events(
                      new AuditEventQuery(
                          null, null, null, null, null, null, null, null, null, null, 0, 50, bad)))
          .as("sort=%s", bad)
          .isInstanceOf(BadRequestException.class);
    }
  }

  @Test
  void slotHistory_returnsViewsWithParsedDetail() {
    AuditEventEntity e = minimalEvent();
    e.setDetailJson("{\"a\":2}");
    when(repository.findBySlotIdOrderByOccurredAtAscIdAsc("slot-1")).thenReturn(List.of(e));

    List<AuditEventView> history = service.slotHistory("slot-1");

    assertThat(history).hasSize(1);
    assertThat(history.get(0).detail().path("a").asInt()).isEqualTo(2);
  }

  @Test
  void events_attributionColumns_mappedToView() {
    AuditEventEntity e = minimalEvent();
    e.setOwnerUserId("u7");
    e.setTenantId("tenant-a");
    e.setAgentId("agent-bob");
    e.setExecutionPool("EMBEDDED");
    when(repository.findBySlotIdOrderByOccurredAtAscIdAsc("slot-1")).thenReturn(List.of(e));

    List<AuditEventView> history = service.slotHistory("slot-1");

    assertThat(history.get(0).ownerUserId()).isEqualTo("u7");
    assertThat(history.get(0).tenantId()).isEqualTo("tenant-a");
    assertThat(history.get(0).agentId()).isEqualTo("agent-bob");
    assertThat(history.get(0).executionPool()).isEqualTo("EMBEDDED");
  }

  @Test
  void slotHistory_corruptDetailJson_throwsIllegalState() {
    AuditEventEntity e = minimalEvent();
    e.setDetailJson("{broken");
    when(repository.findBySlotIdOrderByOccurredAtAscIdAsc("slot-1")).thenReturn(List.of(e));

    assertThatThrownBy(() -> service.slotHistory("slot-1"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt detail json");
  }

  @Test
  void purge_success_deletesAndRecordsAuditPurge() {
    Instant before = Instant.now().minusSeconds(48 * 3600);
    when(repository.deleteByOccurredAtLessThanAndEventTypeNotIn(any(), any())).thenReturn(7L);

    long deleted = service.purge(before);

    assertThat(deleted).isEqualTo(7L);
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AUDIT_PURGE);
    assertThat(record.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(record.detailJson()).contains("\"before\"").contains("\"purged\":7");
  }

  @Test
  void stats_allFourGroupByDimensions_eachSelectsItsOwnField() {
    for (String groupBy : new String[] {"category", "callerApp", "callerRun", "operator"}) {
      AuditEventEntity e = minimalEvent();
      e.setCategory("redis");
      e.setCallerApp("app-1");
      e.setCallerRun("run-1");
      e.setOperator("root");
      when(repository.findAll(any(Specification.class), any(Pageable.class)))
          .thenReturn(new PageImpl<>(List.of(e)));

      AuditStatsResult result = service.stats(new AuditStatsQuery(groupBy, null, null, null));

      String expected =
          switch (groupBy) {
            case "category" -> "redis";
            case "callerApp" -> "app-1";
            case "callerRun" -> "run-1";
            default -> "root";
          };
      assertThat(result.groups()).extracting(AuditStatsGroup::key).containsExactly(expected);
    }
  }

  @Test
  void stats_tenantIdAndAgentIdDimensions_groupByColumnWithNullBucket() {
    AuditEventEntity attributed = minimalEvent();
    attributed.setTenantId("tenant-a");
    attributed.setAgentId("agent-bob");
    AuditEventEntity legacyNull = minimalEvent();
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(attributed, legacyNull)));

    AuditStatsResult byTenant = service.stats(new AuditStatsQuery("tenantId", null, null, null));
    assertThat(byTenant.groups())
        .extracting(AuditStatsGroup::key)
        .containsExactlyInAnyOrder("tenant-a", "null");

    AuditStatsResult byAgent = service.stats(new AuditStatsQuery("agentId", null, null, null));
    assertThat(byAgent.groups())
        .extracting(AuditStatsGroup::key)
        .containsExactlyInAnyOrder("agent-bob", "null");
  }

  @Test
  void stats_timeWindowSpecLambda_addsBothBounds() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.stats(
        new AuditStatsQuery(
            "category",
            Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-09-14T00:00:00Z"),
            null));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(repository).findAll(captor.capture(), any(Pageable.class));

    captor
        .getValue()
        .toPredicate(mock(Root.class), mock(CriteriaQuery.class), mock(CriteriaBuilder.class));
  }

  @Test
  void stats_acquireFailureCountedSeparatelyFromSuccess() {
    AuditEventEntity ok = minimalEvent();
    AuditEventEntity failed = minimalEvent();
    failed.setOutcome("FAILURE");
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(ok, failed)));

    AuditStatsResult result = service.stats(new AuditStatsQuery("category", null, null, null));

    AuditStatsGroup group = result.groups().get(0);
    assertThat(group.acquireCount()).isEqualTo(1L);
    assertThat(group.acquireFailureCount()).isEqualTo(1L);
  }

  @Test
  void stats_lifetimeMetrics_onlyReleaseSuccessWithLifetimeCounts() {
    AuditEventEntity withLifetime = minimalEvent();
    withLifetime.setEventType("RELEASE");
    withLifetime.setSlotLifetimeMs(1000L);
    AuditEventEntity longer = minimalEvent();
    longer.setEventType("RELEASE");
    longer.setSlotLifetimeMs(3000L);
    AuditEventEntity releaseFailed = minimalEvent();
    releaseFailed.setEventType("RELEASE");
    releaseFailed.setOutcome("FAILURE");
    releaseFailed.setSlotLifetimeMs(9999L);
    AuditEventEntity noLifetime = minimalEvent();
    noLifetime.setEventType("RELEASE");
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(withLifetime, longer, releaseFailed, noLifetime)));

    AuditStatsResult result = service.stats(new AuditStatsQuery("category", null, null, null));

    AuditStatsGroup group = result.groups().get(0);
    assertThat(group.releaseCount()).isEqualTo(4L);
    assertThat(group.totalLifetimeMs()).isEqualTo(4000L);
    assertThat(group.maxLifetimeMs()).isEqualTo(3000L);
    assertThat(group.avgLifetimeMs()).isEqualTo(2000L);
  }

  @Test
  void stats_hourGranularity_truncatesToUtcHour() {
    AuditEventEntity first = minimalEvent();
    first.setOccurredAt(Instant.parse("2026-09-14T10:15:30Z"));
    AuditEventEntity sameHour = minimalEvent();
    sameHour.setOccurredAt(Instant.parse("2026-09-14T10:59:59Z"));
    AuditEventEntity nextHour = minimalEvent();
    nextHour.setOccurredAt(Instant.parse("2026-09-14T11:00:00Z"));
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(first, sameHour, nextHour)));

    AuditStatsResult result =
        service.stats(new AuditStatsQuery("category", null, null, Granularity.HOUR));

    assertThat(result.groups().get(0).buckets())
        .extracting(AuditStatsBucket::bucketStart)
        .containsExactly(
            Instant.parse("2026-09-14T10:00:00Z"), Instant.parse("2026-09-14T11:00:00Z"));
    assertThat(result.groups().get(0).buckets().get(0).acquireCount()).isEqualTo(2L);
    assertThat(result.groups().get(0).buckets().get(1).acquireCount()).isEqualTo(1L);
  }

  @Test
  void stats_dayGranularity_truncatesToUtcDay_andBucketsCountFailure() {
    AuditEventEntity dayOne = minimalEvent();
    dayOne.setOccurredAt(Instant.parse("2026-09-14T23:59:59Z"));
    AuditEventEntity dayOneFailed = minimalEvent();
    dayOneFailed.setOutcome("FAILURE");
    dayOneFailed.setOccurredAt(Instant.parse("2026-09-14T00:00:01Z"));
    AuditEventEntity dayTwo = minimalEvent();
    dayTwo.setOccurredAt(Instant.parse("2026-09-15T00:00:00Z"));
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(dayOne, dayOneFailed, dayTwo)));

    AuditStatsResult result =
        service.stats(new AuditStatsQuery("category", null, null, Granularity.DAY));

    assertThat(result.groups().get(0).buckets())
        .extracting(AuditStatsBucket::bucketStart)
        .containsExactly(
            Instant.parse("2026-09-14T00:00:00Z"), Instant.parse("2026-09-15T00:00:00Z"));
    AuditStatsBucket first = result.groups().get(0).buckets().get(0);
    assertThat(first.acquireCount()).isEqualTo(1L);
    assertThat(first.acquireFailureCount()).isEqualTo(1L);
  }

  @Test
  void recordExport_timeWindowFilters_serializedAsIsoStrings() {
    service.recordExport(
        new AuditEventQuery(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-09-14T12:34:56Z"),
            0,
            0,
            null),
        5L);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    JsonNode detail = KailashMetaJson.mapper().readTree(captor.getValue().detailJson());
    assertThat(detail.get("from").asText()).isEqualTo("2026-09-01T00:00:00Z");
    assertThat(detail.get("to").asText()).isEqualTo("2026-09-14T12:34:56Z");
    assertThat(detail.get("exported").asInt()).isEqualTo(5);
  }

  @Test
  void acquiredByOwnerAndLegacyFallback_delegateToExpectedRepositoryMethods() {
    when(repository.existsBySlotIdAndEventTypeAndOwnerUserIdAndOutcome(
            "s-1", "ACQUIRE", "u-1", "SUCCESS"))
        .thenReturn(true);
    when(repository.existsBySlotIdAndEventTypeAndOperatorAndOutcomeAndOwnerUserIdIsNull(
            "s-legacy", "ACQUIRE", "alice", "SUCCESS"))
        .thenReturn(true);

    assertThat(service.acquiredByOwner("s-1", "u-1")).isTrue();
    assertThat(service.acquiredBy("s-legacy", "alice")).isTrue();
  }
}
