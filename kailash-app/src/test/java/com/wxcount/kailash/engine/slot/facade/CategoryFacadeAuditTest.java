/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryFacadeAuditTest {

  private static final String CATEGORY = "redis";

  @Mock private CategoryService categoryService;
  @Mock private CategoryEnablement enablement;
  @Mock private InstanceService instanceService;
  @Mock private AuditService auditService;

  private CategoryFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "root", UserRole.ROOT);

    facade =
        new CategoryFacade(
            categoryService, instanceService, enablement, auditService, () -> facade);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "enable success -> records CATEGORY_ENABLE/SUCCESS (operator=authenticated user, API, detailJson enabled:true)")
  void enable_success_recordsCategoryEnable() {
    facade.enable(CATEGORY);

    AuditEventRecord r = captureRecord();
    assertThat(r.eventType()).isEqualTo(AuditEventType.CATEGORY_ENABLE);
    assertThat(r.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(r.category()).isEqualTo(CATEGORY);
    assertThat(r.operator()).isEqualTo("root");
    assertThat(r.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(r.detailJson()).isEqualTo("{\"enabled\":true}");
    assertThat(r.failureReason()).isNull();
    assertDurationBounded(r);
    verify(enablement).setEnabled(CATEGORY, true);
  }

  @Test
  @DisplayName(
      "disable success (idle) -> records CATEGORY_DISABLE/SUCCESS with detailJson enabled:false")
  void disable_success_recordsCategoryDisable() {
    when(categoryService.countActiveSlots(CATEGORY)).thenReturn(0L);

    facade.disable(CATEGORY);

    AuditEventRecord r = captureRecord();
    assertThat(r.eventType()).isEqualTo(AuditEventType.CATEGORY_DISABLE);
    assertThat(r.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(r.category()).isEqualTo(CATEGORY);
    assertThat(r.operator()).isEqualTo("root");
    assertThat(r.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(r.detailJson()).isEqualTo("{\"enabled\":false}");
    assertThat(r.failureReason()).isNull();
    assertDurationBounded(r);
    verify(instanceService).lockAllForCategory(CATEGORY);
    verify(enablement).setEnabled(CATEGORY, false);
  }

  @Test
  @DisplayName(
      "disable rejected with active slots -> 409 propagated unchanged AND records CATEGORY_DISABLE/FAILURE with activeSlotCount")
  void disable_activeSlots_409_recordsFailureWithCount() {
    when(categoryService.countActiveSlots(CATEGORY)).thenReturn(5L);

    assertThatThrownBy(() -> facade.disable(CATEGORY))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));

    AuditEventRecord r = captureRecord();
    assertThat(r.eventType()).isEqualTo(AuditEventType.CATEGORY_DISABLE);
    assertThat(r.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(r.category()).isEqualTo(CATEGORY);
    assertThat(r.operator()).isEqualTo("root");
    assertThat(r.triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(r.failureReason()).contains("ConflictException").contains("has 5 slots");
    assertThat(r.detailJson()).isEqualTo("{\"activeSlotCount\":5}");
    assertDurationBounded(r);
  }

  @Test
  @DisplayName(
      "disable flip rejected (setEnabled conflict after idle count 0) -> 409 + FAILURE audit carries"
          + " activeSlotCount:0")
  void disable_flipConflict_recordsFailureWithZeroCount() {
    when(categoryService.countActiveSlots(CATEGORY)).thenReturn(0L);
    doThrow(new ConflictException(SlotErrorCode.SLOT_STATE_CONFLICT, "flip raced"))
        .when(enablement)
        .setEnabled(CATEGORY, false);

    assertThatThrownBy(() -> facade.disable(CATEGORY)).isInstanceOf(ConflictException.class);

    AuditEventRecord r = captureRecord();
    assertThat(r.eventType()).isEqualTo(AuditEventType.CATEGORY_DISABLE);
    assertThat(r.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(r.category()).isEqualTo(CATEGORY);
    assertThat(r.detailJson()).isEqualTo("{\"activeSlotCount\":0}");
    assertDurationBounded(r);
  }

  private static void assertDurationBounded(AuditEventRecord r) {
    assertThat(r.durationMs()).isBetween(0L, 60_000L);
  }

  private AuditEventRecord captureRecord() {
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    return captor.getValue();
  }
}
