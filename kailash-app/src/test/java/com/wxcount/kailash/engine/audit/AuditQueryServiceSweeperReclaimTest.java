/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit;

import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService.SweeperReclaim;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditQueryServiceSweeperReclaimTest {

  private static final String SLOT_ID = "slot-V1StGXR8_Z5jdHi6B-myT";

  private static final Instant RECLAIMED_AT = Instant.parse("2026-11-24T01:26:16Z");

  @Mock AuditEventRepository repository;
  @Mock AuditService auditService;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  private static AuditEventEntity reclaimRow(String detailJson) {
    AuditEventEntity row = new AuditEventEntity();
    row.setOccurredAt(RECLAIMED_AT);
    row.setDetailJson(detailJson);
    return row;
  }

  private void stubAnchor(Optional<AuditEventEntity> row) {
    when(repository.findFirstBySlotIdAndEventTypeAndTriggerSourceAndOutcomeOrderByOccurredAtDesc(
            eq(SLOT_ID),
            eq(AuditEventType.RELEASE.name()),
            eq(TriggerSource.SWEEPER.name()),
            eq(AuditEventRecord.OUTCOME_SUCCESS)))
        .thenReturn(row);
  }

  @Test
  void hit_expiredDetail_occurredAtAndExpiresAtParsed() {
    stubAnchor(Optional.of(reclaimRow("{\"expiresAt\":\"2026-11-23T16:26:16Z\"}")));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result)
        .contains(new SweeperReclaim(RECLAIMED_AT, Instant.parse("2026-11-23T16:26:16Z")));
  }

  @Test
  void hit_notExpiredDetail_recordReturnedVerbatim() {
    stubAnchor(Optional.of(reclaimRow("{\"expiresAt\":\"2026-11-24T02:26:16Z\"}")));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result)
        .contains(new SweeperReclaim(RECLAIMED_AT, Instant.parse("2026-11-24T02:26:16Z")));
  }

  @Test
  void hit_detailWithoutExpiresField_expiresAtNull() {
    stubAnchor(Optional.of(reclaimRow("{\"forceDrop\":true,\"unrelated\":1}")));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result).contains(new SweeperReclaim(RECLAIMED_AT, null));
  }

  @Test
  void hit_nullDetailJson_expiresAtNull() {
    stubAnchor(Optional.of(reclaimRow(null)));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result).contains(new SweeperReclaim(RECLAIMED_AT, null));
  }

  @Test
  void hit_unparsableExpiresAt_expiresAtNull() {
    stubAnchor(Optional.of(reclaimRow("{\"expiresAt\":\"not-a-time\"}")));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result).contains(new SweeperReclaim(RECLAIMED_AT, null));
  }

  @Test
  void hit_blankExpiresAt_expiresAtNull() {
    stubAnchor(Optional.of(reclaimRow("{\"expiresAt\":\"\"}")));

    Optional<SweeperReclaim> result =
        new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID);

    assertThat(result).contains(new SweeperReclaim(RECLAIMED_AT, null));
  }

  @Test
  void miss_emptyWithAnchorVerified() {
    stubAnchor(Optional.empty());

    assertThat(new AuditQueryService(repository, auditService).sweeperReclaimOf(SLOT_ID)).isEmpty();
    verify(repository)
        .findFirstBySlotIdAndEventTypeAndTriggerSourceAndOutcomeOrderByOccurredAtDesc(
            SLOT_ID,
            AuditEventType.RELEASE.name(),
            TriggerSource.SWEEPER.name(),
            AuditEventRecord.OUTCOME_SUCCESS);
  }
}
