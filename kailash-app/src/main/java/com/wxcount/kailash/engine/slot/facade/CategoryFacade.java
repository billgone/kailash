/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import com.wxcount.kailash.sdk.api.CategoriesApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
public class CategoryFacade implements CategoriesApi {

  private final CategoryService categoryService;
  private final InstanceService instanceService;
  private final CategoryEnablement enablement;
  private final AuditService auditService;
  private final ObjectFactory<CategoryFacade> self;

  public CategoryFacade(
      CategoryService categoryService,
      InstanceService instanceService,
      CategoryEnablement enablement,
      AuditService auditService,
      ObjectFactory<CategoryFacade> self) {
    this.categoryService = categoryService;
    this.instanceService = instanceService;
    this.enablement = enablement;
    this.auditService = auditService;
    this.self = self;
  }

  @Override
  @Transactional(readOnly = true)
  public List<CategoryInfo> listCategories() {
    return categoryService.listCategories(Authz.tenantOf(AuthContext.get()));
  }

  @Override
  @Transactional(readOnly = true)
  public CategoryDetail getCategoryDetail(String category) {
    return categoryService.getCategoryDetail(category, Authz.tenantOf(AuthContext.get()));
  }

  @Override
  @Transactional
  public void enable(String category) {

    long startMillis = System.currentTimeMillis();
    Authz.requireRoot(AuthContext.get(), "category enable/disable");
    categoryService.requireKnown(category);
    enablement.setEnabled(category, true);
    log.info(
        "[category] enabled: category={}, operator={}", category, AuthContext.get().username());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.CATEGORY_ENABLE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .category(category)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .durationMs(System.currentTimeMillis() - startMillis)
            .detailJson(enabledDetailJson(true))
            .build());
  }

  @Override
  public void disable(String category) {

    long startMillis = System.currentTimeMillis();

    Authz.requireRoot(AuthContext.get(), "category enable/disable");
    categoryService.requireKnown(category);
    long[] activeOut = {-1};
    try {

      self.getObject().disableInTransaction(category, activeOut, startMillis);
    } catch (ConflictException e) {

      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.CATEGORY_DISABLE)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .category(category)
              .operator(AuthContext.get().username())
              .triggerSource(TriggerSource.API)
              .failureReason(e.toString())
              .durationMs(System.currentTimeMillis() - startMillis)
              .detailJson(activeOut[0] >= 0 ? activeSlotCountDetailJson(activeOut[0]) : null)
              .build());
      throw e;
    }
    log.info(
        "[category] disabled: category={}, operator={}, activeSlots={}",
        category,
        AuthContext.get().username(),
        activeOut[0]);
  }

  @Transactional
  public void disableInTransaction(String category, long[] activeOut, long startMillis) {
    instanceService.lockAllForCategory(category);
    long active = categoryService.countActiveSlots(category);
    activeOut[0] = active;
    if (active > 0) {
      throw new ConflictException(
          SlotErrorCode.SLOT_STATE_CONFLICT,
          "category " + category + " has " + active + " slots, release them first");
    }
    enablement.setEnabled(category, false);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.CATEGORY_DISABLE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .category(category)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .durationMs(System.currentTimeMillis() - startMillis)
            .detailJson(enabledDetailJson(false))
            .build());
  }

  private static String enabledDetailJson(boolean enabled) {
    return KailashMetaJson.mapper().writeValueAsString(Map.of("enabled", enabled));
  }

  private static String activeSlotCountDetailJson(long active) {
    return KailashMetaJson.mapper().writeValueAsString(Map.of("activeSlotCount", active));
  }
}
