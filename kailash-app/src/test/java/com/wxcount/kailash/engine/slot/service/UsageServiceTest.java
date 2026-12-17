/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyEntity;
import com.wxcount.kailash.engine.slot.repository.SlotStatsHourlyRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UsageSummaryPage;
import com.wxcount.kailash.sdk.dto.UsageSummaryView;
import com.wxcount.kailash.sdk.dto.UsageSummaryView.CategoryDataVolume;
import com.wxcount.kailash.sdk.dto.UsageSummaryView.LatestHour;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.jpa.domain.Specification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UsageServiceTest {

  private static final CurrentUser USER =
      new CurrentUser("u-self", "self-name", UserRole.USER, null);
  private static final CurrentUser ROOT = new CurrentUser("u-root", "root", UserRole.ROOT, null);

  private static final Instant T0 = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  private AuditEventRepository auditEventRepository;
  private SnapshotRepository snapshotRepository;
  private SlotStatsHourlyRepository hourlyRepository;
  private UserRepository userRepository;
  private UsageService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    auditEventRepository = mock(AuditEventRepository.class);
    snapshotRepository = mock(SnapshotRepository.class);
    hourlyRepository = mock(SlotStatsHourlyRepository.class);
    userRepository = mock(UserRepository.class);
    service =
        new UsageService(
            auditEventRepository,
            snapshotRepository,
            hourlyRepository,
            userRepository,
            emptyProvider());

  }

  @Test
  @DisplayName("USER 恒自己单行：六度量/快照/latestHour 齐全，owner 参数无效化")
  void userSummary_singleRow_ownData() {
    Instant h2 = T0.truncatedTo(ChronoUnit.HOURS);
    Instant h1 = h2.minusSeconds(3600);
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(
                auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u-self", "self-name", null, T0),
                auditRow(
                    AuditEventType.RELEASE,
                    "SUCCESS",
                    "u-self",
                    "self-name",
                    1000L,
                    T0.minusSeconds(60))));
    when(snapshotRepository.countByOwner("u-self")).thenReturn(2L);
    when(snapshotRepository.sumSizeByOwner("u-self")).thenReturn(400L);
    when(hourlyRepository.findByOwner("u-self"))
        .thenReturn(
            List.of(
                hourlyRow(h2, "u-self", "redis", 10L),
                hourlyRow(h2, "u-self", "postgresql", null),
                hourlyRow(h1, "u-self", "redis", 5L),
                hourlyRow(h2, "u-other", "redis", 99L)));

    UsageSummaryPage page = service.usageSummary(USER, null, null, 0, 20, "u-other");

    assertThat(page.total()).isEqualTo(1);
    assertThat(page.items()).hasSize(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.ownerUserId()).isEqualTo("u-self");
    assertThat(row.acquireCount()).isEqualTo(1);
    assertThat(row.acquireFailureCount()).isZero();
    assertThat(row.releaseCount()).isEqualTo(1);
    assertThat(row.avgLifetimeMs()).isEqualTo(1000);
    assertThat(row.maxLifetimeMs()).isEqualTo(1000);
    assertThat(row.totalLifetimeMs()).isEqualTo(1000);
    assertThat(row.snapshotCount()).isEqualTo(2);
    assertThat(row.snapshotBytesTotal()).isEqualTo(400);

    LatestHour latest = row.latestHour();
    assertThat(latest).isNotNull();
    assertThat(latest.hourBucket()).isEqualTo(h2);
    assertThat(latest.categories())
        .containsExactly(
            new CategoryDataVolume("postgresql", null), new CategoryDataVolume("redis", 10L));

    assertThat(specOwnerEqualityValue()).isEqualTo("u-self");
  }

  @Test
  @DisplayName("ROOT 按 owner_user_id 分页全量，owner 参数精确过滤")
  void rootSummary_paginatesUnion_andOwnerFilter() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);

    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(List.of(auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u2", "u2", null, T0)));
    when(snapshotRepository.findAll(any(Specification.class)))
        .thenReturn(List.of(snapshotRow("u3")));
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 1L)));

    UsageSummaryPage page0 = service.usageSummary(ROOT, null, null, 0, 2, null);
    assertThat(page0.total()).isEqualTo(3);
    assertThat(page0.items()).extracting(UsageSummaryView::ownerUserId).containsExactly("u1", "u2");

    UsageSummaryPage page1 = service.usageSummary(ROOT, null, null, 1, 2, null);
    assertThat(page1.total()).isEqualTo(3);
    assertThat(page1.items()).extracting(UsageSummaryView::ownerUserId).containsExactly("u3");

    UsageSummaryPage filtered = service.usageSummary(ROOT, null, null, 0, 20, "u2");
    assertThat(filtered.total()).isEqualTo(1);
    assertThat(filtered.items()).extracting(UsageSummaryView::ownerUserId).containsExactly("u2");

    UsageSummaryPage none = service.usageSummary(ROOT, null, null, 0, 20, "u-nobody");
    assertThat(none.total()).isZero();
    assertThat(none.items()).isEmpty();
  }

  @Test
  @DisplayName("sweeper 回收行（operator=system）计入持有者 u1 的 releaseCount 与 lifetime")
  void sweeperReclaimedRelease_countsTowardOwner() {
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(

                auditRow(AuditEventType.RELEASE, "SUCCESS", "u1", "system", 5000L, T0)));
    UsageSummaryPage page = service.usageSummary(ROOT, null, null, 0, 20, "u1");

    assertThat(page.items()).hasSize(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.ownerUserId()).isEqualTo("u1");
    assertThat(row.releaseCount()).isEqualTo(1);
    assertThat(row.totalLifetimeMs()).isEqualTo(5000);
    assertThat(row.maxLifetimeMs()).isEqualTo(5000);
    assertThat(row.avgLifetimeMs()).isEqualTo(5000);
  }

  @Test
  @DisplayName("已删用户（目录查无）仍出行，username=null")
  void deletedUser_rowKept_usernameNull() {
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u-gone", "u-gone", null, T0)));
    when(hourlyRepository.findAll()).thenReturn(List.of());

    when(userRepository.findAllById(anyCollection())).thenReturn(List.of());

    UsageSummaryPage page = service.usageSummary(ROOT, null, null, 0, 20, null);

    assertThat(page.total()).isEqualTo(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.ownerUserId()).isEqualTo("u-gone");
    assertThat(row.username()).isNull();
    assertThat(row.acquireCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("sizeBytes=NULL 的快照计入 snapshotCount、不计入 snapshotBytesTotal")
  void nullSizeBytes_countedButNotSummed() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class))).thenReturn(List.of());
    when(snapshotRepository.findAll(any(Specification.class))).thenReturn(List.of());

    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 3L)));

    when(snapshotRepository.countByOwner("u1")).thenReturn(2L);
    when(snapshotRepository.sumSizeByOwner("u1")).thenReturn(100L);

    UsageSummaryPage page = service.usageSummary(ROOT, null, null, 0, 20, "u1");

    assertThat(page.total()).isEqualTo(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.snapshotCount()).isEqualTo(2);
    assertThat(row.snapshotBytesTotal()).isEqualTo(100);
  }

  @Test
  @DisplayName("from/to 只收窄六度量窗，snapshot 与 latestHour 不受窗口限制")
  void windowOnlyAffectsSixMetrics() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(
                auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0.minusSeconds(60)),
                auditRow(
                    AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0.minusSeconds(600))));
    when(snapshotRepository.countByOwner("u1")).thenReturn(1L);
    when(snapshotRepository.sumSizeByOwner("u1")).thenReturn(7L);
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 10L)));

    UsageSummaryPage page = service.usageSummary(ROOT, T0.minusSeconds(120), T0, 0, 20, "u1");

    UsageSummaryView row = page.items().get(0);
    assertThat(row.acquireCount()).isEqualTo(1);

    assertThat(page.total()).isEqualTo(1);

    assertThat(row.snapshotCount()).isEqualTo(1);
    assertThat(row.snapshotBytesTotal()).isEqualTo(7);
    assertThat(row.latestHour()).isNotNull();
    assertThat(row.latestHour().hourBucket()).isEqualTo(h);
    assertThat(row.latestHour().categories()).containsExactly(new CategoryDataVolume("redis", 10L));
  }

  @Test
  @DisplayName("只有 hourly rollup 行的用户也出行（audit/snapshot 两源皆空）")
  void hourlyOnlyUser_stillGetsRow() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class))).thenReturn(List.of());
    when(snapshotRepository.findAll(any(Specification.class))).thenReturn(List.of());
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u-h", "redis", 3L)));

    UsageSummaryPage page = service.usageSummary(ROOT, null, null, 0, 20, null);

    assertThat(page.total()).isEqualTo(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.ownerUserId()).isEqualTo("u-h");
    assertThat(row.acquireCount()).isZero();
    assertThat(row.snapshotCount()).isZero();
    assertThat(row.latestHour().categories()).containsExactly(new CategoryDataVolume("redis", 3L));
  }

  @Test
  @DisplayName("external 形态 username 走目录批量解析，目录查无的行 username=null")
  void externalMode_usernamesFromDirectory() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(
                auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0),
                auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u-gone", "u-gone", null, T0)));
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 1L)));

    RemoteUserDirectory.DirectoryUser alice =
        new RemoteUserDirectory.DirectoryUser("u1", "alice-name", "Alice", "active", List.of());
    RemoteUserDirectory.DirectorySnapshot snapshot =
        new RemoteUserDirectory.DirectorySnapshot(List.of(alice));
    RemoteUserDirectory directory = mock(RemoteUserDirectory.class);
    when(directory.current()).thenReturn(Optional.of(snapshot));

    UsageService external =
        new UsageService(
            auditEventRepository,
            snapshotRepository,
            hourlyRepository,
            userRepository,
            providerOf(directory));
    UsageSummaryPage page = external.usageSummary(ROOT, null, null, 0, 20, null);

    assertThat(page.total()).isEqualTo(2);
    assertThat(page.items())
        .extracting(UsageSummaryView::ownerUserId, UsageSummaryView::username)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("u-gone", null),
            org.assertj.core.groups.Tuple.tuple("u1", "alice-name"));

    verify(userRepository, never()).findAllById(anyCollection());
  }

  @Test
  @DisplayName("USER hourly 读腿收窄：findByOwner(自己)，从不全表 findAll")
  void userSummary_hourlyReadNarrowedByOwner() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class))).thenReturn(List.of());
    when(hourlyRepository.findByOwner("u-self"))
        .thenReturn(List.of(hourlyRow(h, "u-self", "redis", 7L)));

    UsageSummaryPage page = service.usageSummary(USER, null, null, 0, 20, null);

    verify(hourlyRepository).findByOwner("u-self");
    verify(hourlyRepository, never()).findAll();
    assertThat(page.total()).isEqualTo(1);
    assertThat(page.items().get(0).latestHour().categories())
        .containsExactly(new CategoryDataVolume("redis", 7L));
  }

  @Test
  @DisplayName("ROOT 页码越界（page = totalPages）返回空 items，total 不变")
  void rootSummary_pageBeyondLast_emptyItems() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);

    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(List.of(auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u2", "u2", null, T0)));
    when(snapshotRepository.findAll(any(Specification.class)))
        .thenReturn(List.of(snapshotRow("u3")));
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 1L)));

    UsageSummaryPage page = service.usageSummary(ROOT, null, null, 2, 2, null);

    assertThat(page.total()).isEqualTo(3);
    assertThat(page.items()).isEmpty();
  }

  @Test
  @DisplayName("极大 page（Integer.MAX_VALUE）不溢出不抛异常：返回空 items，total 不变")
  void rootSummary_hugePage_noOverflow_emptyItems() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(List.of(auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0)));
    when(hourlyRepository.findAll()).thenReturn(List.of(hourlyRow(h, "u1", "redis", 1L)));

    UsageSummaryPage page = service.usageSummary(ROOT, null, null, Integer.MAX_VALUE, 100, null);

    assertThat(page.total()).isEqualTo(1);
    assertThat(page.items()).isEmpty();
  }

  @Test
  @DisplayName("ROOT from/to 非空：六度量独立读腿下推 occurredAt 窗 + eventType IN，并集读腿恒无窗")
  @SuppressWarnings("unchecked")
  void rootSummary_windowPushedDown_metricsLegWindowed_unionLegUnwindowed() {
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(
                auditRow(AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0.minusSeconds(60)),
                auditRow(
                    AuditEventType.ACQUIRE, "SUCCESS", "u1", "u1", null, T0.minusSeconds(600))));
    Instant from = T0.minusSeconds(120);
    Instant to = T0;

    UsageSummaryPage page = service.usageSummary(ROOT, from, to, 0, 20, null);

    assertThat(page.total()).isEqualTo(1);
    assertThat(page.items().get(0).acquireCount()).isEqualTo(1);

    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(auditEventRepository, times(2)).findAll(captor.capture());

    boolean windowedLegSeen = false;
    boolean unwindowedLegSeen = false;
    for (Specification<AuditEventEntity> spec : captor.getAllValues()) {
      Root<AuditEventEntity> root = mock(Root.class, Answers.RETURNS_DEEP_STUBS);
      CriteriaBuilder cb = mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS);
      spec.toPredicate(root, mock(CriteriaQuery.class), cb);
      boolean windowed =
          mockingDetails(cb).getInvocations().stream()
              .anyMatch(
                  invocation -> "greaterThanOrEqualTo".equals(invocation.getMethod().getName()));
      if (windowed) {

        windowedLegSeen = true;
        verify(cb).greaterThanOrEqualTo(eq(root.<Instant>get("occurredAt")), eq(from));
        verify(cb).lessThanOrEqualTo(eq(root.<Instant>get("occurredAt")), eq(to));

        ArgumentCaptor<Collection<Object>> inValues = ArgumentCaptor.forClass(Collection.class);
        verify(root.<Object>get("eventType")).in(inValues.capture());
        assertThat(inValues.getValue()).containsExactlyInAnyOrder("ACQUIRE", "RELEASE");
      } else {

        unwindowedLegSeen = true;
      }
    }
    assertThat(windowedLegSeen).as("带窗度量读腿在场").isTrue();
    assertThat(unwindowedLegSeen).as("无窗并集读腿在场").isTrue();
  }

  @Test
  @DisplayName("FAILURE outcome 的 ACQUIRE 行计入 acquireFailureCount；窗外（晚于上界）与 null owner 行不计")
  void sixMetrics_failureOutcome_windowUpperBound_nullOwnerFiltered() {
    Instant h = T0.truncatedTo(ChronoUnit.HOURS);
    when(auditEventRepository.findAll(any(Specification.class)))
        .thenReturn(
            List.of(

                auditRow(AuditEventType.ACQUIRE, "FAILURE", "u-self", "self-name", null, T0),

                auditRow(
                    AuditEventType.ACQUIRE,
                    "SUCCESS",
                    "u-self",
                    "self-name",
                    null,
                    T0.plusSeconds(120)),

                auditRow(AuditEventType.ACQUIRE, "FAILURE", null, "self-name", null, T0)));

    when(hourlyRepository.findByOwner("u-self"))
        .thenReturn(List.of(hourlyRow(h, "u-self", "redis", 7L), hourlyRow(h, null, "redis", 99L)));

    UsageSummaryPage page = service.usageSummary(USER, null, T0, 0, 20, null);

    assertThat(page.total()).isEqualTo(1);
    UsageSummaryView row = page.items().get(0);
    assertThat(row.ownerUserId()).isEqualTo("u-self");
    assertThat(row.acquireCount()).isZero();
    assertThat(row.acquireFailureCount()).isEqualTo(1);

    assertThat(row.latestHour().categories()).containsExactly(new CategoryDataVolume("redis", 7L));
  }

  @SuppressWarnings("unchecked")
  private Object specOwnerEqualityValue() {
    ArgumentCaptor<Specification<AuditEventEntity>> captor =
        ArgumentCaptor.forClass(Specification.class);
    verify(auditEventRepository).findAll(captor.capture());
    Root<AuditEventEntity> root = mock(Root.class, Answers.RETURNS_DEEP_STUBS);
    CriteriaBuilder cb = mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS);
    captor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);
    ArgumentCaptor<Object> valueCaptor = ArgumentCaptor.forClass(Object.class);

    verify(cb).equal(eq((Expression<Object>) root.get("ownerUserId")), valueCaptor.capture());
    return String.valueOf(valueCaptor.getValue());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RemoteUserDirectory> emptyProvider() {
    return mock(ObjectProvider.class);
  }

  private static ObjectProvider<RemoteUserDirectory> providerOf(RemoteUserDirectory directory) {
    ObjectProvider<RemoteUserDirectory> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(directory);
    return provider;
  }

  private static AuditEventEntity auditRow(
      AuditEventType eventType,
      String outcome,
      String ownerUserId,
      String operator,
      Long slotLifetimeMs,
      Instant occurredAt) {
    AuditEventEntity row = new AuditEventEntity();
    row.setEventType(eventType.name());
    row.setOutcome(outcome);
    row.setOwnerUserId(ownerUserId);
    row.setOperator(operator);
    row.setTriggerSource(
        "system".equals(operator) ? TriggerSource.SWEEPER.name() : TriggerSource.API.name());
    row.setSlotLifetimeMs(slotLifetimeMs);
    row.setOccurredAt(occurredAt);
    return row;
  }

  private static SlotStatsHourlyEntity hourlyRow(
      Instant hourBucket, String owner, String category, Long docCountLastSum) {
    SlotStatsHourlyEntity row = new SlotStatsHourlyEntity();
    row.setHourBucket(hourBucket);
    row.setOwner(owner);
    row.setCategory(category);
    row.setSlotCount(1L);
    row.setSampleCount(1L);
    row.setDocCountLastSum(docCountLastSum);
    return row;
  }

  private static SnapshotEntity snapshotRow(String owner) {
    SnapshotEntity row = new SnapshotEntity();
    row.setSnapshotId("snap-" + owner);
    row.setSlotId("slot-" + owner);
    row.setOwner(owner);
    row.setCreatedAt(T0);
    row.setAutoDeleteOnRelease(false);
    return row;
  }
}
