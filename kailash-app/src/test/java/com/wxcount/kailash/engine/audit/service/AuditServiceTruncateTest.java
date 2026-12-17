/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditServiceTruncateTest {

  @Mock AuditEventRepository repository;
  @Mock EntityManagerFactory entityManagerFactory;

  @org.junit.jupiter.api.BeforeAll
  static void installMetaJson() {

    com.wxcount.kailash.engine.config.KailashMetaJson.install(
        tools.jackson.databind.json.JsonMapper.builder().build());
  }

  @Test
  void record_overlongOperatorAndDetailJson_truncatedToLimits() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    String longOperator = "u".repeat(300);
    String longDetail = "d".repeat(70_000);

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.LOGIN_FAILED)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .operator(longOperator)
            .triggerSource(TriggerSource.API)
            .detailJson(longDetail)
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    AuditEventEntity saved = captor.getValue();

    assertThat(AuditService.OPERATOR_MAX).isEqualTo(255);
    assertThat(AuditService.DETAIL_JSON_MAX).isEqualTo(65_536);
    assertThat(saved.getOperator()).hasSize(255).isEqualTo(longOperator.substring(0, 255));

    String detail = saved.getDetailJson();
    assertThat(detail).hasSizeLessThanOrEqualTo(AuditService.DETAIL_JSON_MAX);
    tools.jackson.databind.JsonNode node =
        com.wxcount.kailash.engine.config.KailashMetaJson.mapper().readTree(detail);
    assertThat(node.path("_truncated").asBoolean()).isTrue();
    assertThat(node.path("originalLength").asLong()).isEqualTo(70_000L);
    assertThat(node.path("preview").asString())
        .isEqualTo(longDetail.substring(0, AuditService.DETAIL_JSON_MAX / 4));
  }

  @Test
  void record_exactBoundaryAndNull_preservedUnchanged() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    String exactOperator = "o".repeat(AuditService.OPERATOR_MAX);
    String exactDetail = "x".repeat(AuditService.DETAIL_JSON_MAX);

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.LOGIN)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(exactOperator)
            .triggerSource(TriggerSource.API)
            .detailJson(exactDetail)
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    assertThat(captor.getValue().getOperator()).isEqualTo(exactOperator);
    assertThat(captor.getValue().getDetailJson()).isEqualTo(exactDetail);
  }
}
