/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditQueryServiceStatsTest {

  private AuditEventRepository repository;
  private AuditQueryService service;

  @BeforeEach
  void setUp() {
    repository = mock(AuditEventRepository.class);
    service = new AuditQueryService(repository, mock(AuditService.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void stats_noWindow_clampsToDefault30DayWindowAndRequestsMaxRowsPlusOne() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    Instant before = Instant.now();
    AuditStatsResult result = service.stats(new AuditStatsQuery("category", null, null, null));
    Instant after = Instant.now();

    assertThat(AuditQueryService.STATS_MAX_ROWS).isEqualTo(50_000);
    assertThat(AuditQueryService.STATS_DEFAULT_WINDOW).isEqualTo(Duration.ofDays(30));
    assertThat(result.to()).isBetween(before, after);
    assertThat(Duration.between(result.from(), result.to())).isEqualTo(Duration.ofDays(30));

    ArgumentCaptor<Specification<AuditEventEntity>> specCaptor =
        ArgumentCaptor.forClass(Specification.class);
    ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
    verify(repository).findAll(specCaptor.capture(), pageableCaptor.capture());

    assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
    assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(50_001);

    Root<AuditEventEntity> root = mock(Root.class);
    Path<Instant> occurredAtPath = mock(Path.class);
    when(root.<Instant>get("occurredAt")).thenReturn(occurredAtPath);
    CriteriaBuilder cb = mock(CriteriaBuilder.class);
    specCaptor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);
    verify(cb).greaterThanOrEqualTo(eq(occurredAtPath), eq(result.from()));
    verify(cb).lessThanOrEqualTo(eq(occurredAtPath), eq(result.to()));
  }

  @Test
  @SuppressWarnings("unchecked")
  void stats_moreThan50000Rows_throwsBadRequest() {
    List<AuditEventEntity> overLimit = Collections.nCopies(50_001, new AuditEventEntity());
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(overLimit));

    assertThatThrownBy(() -> service.stats(new AuditStatsQuery("category", null, null, null)))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT))
        .hasMessage("audit stats window too broad (fetched >50000 rows), narrow from/to");
  }

  @Test
  @SuppressWarnings("unchecked")
  void stats_exact50000Rows_aggregatesNormally() {
    AuditEventEntity row = new AuditEventEntity();
    row.setEventType("ACQUIRE");
    row.setOutcome("SUCCESS");
    row.setCategory("redis");
    row.setOccurredAt(Instant.now());
    List<AuditEventEntity> atLimit = Collections.nCopies(50_000, row);
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(atLimit));

    AuditStatsResult result = service.stats(new AuditStatsQuery("category", null, null, null));

    assertThat(result.groups()).hasSize(1);
    assertThat(result.groups().get(0).key()).isEqualTo("redis");
    assertThat(result.groups().get(0).acquireCount()).isEqualTo(50_000L);
  }

  @Test
  void stats_futureFromWithoutTo_throwsBadRequest() {
    Instant futureFrom = Instant.now().plus(Duration.ofDays(1));

    assertThatThrownBy(() -> service.stats(new AuditStatsQuery("category", futureFrom, null, null)))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT))
        .hasMessageContaining("audit stats window inverted");
    verifyNoInteractions(repository);
  }
}
