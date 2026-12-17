/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.repository.AffinityEntity;
import com.wxcount.kailash.engine.placement.repository.AffinityRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Service
public class AffinityService {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final AffinityRepository affinityRepository;
  private final InstanceRepository instanceRepository;
  private final AuditService auditService;
  private final PlacementProperties properties;

  public AffinityService(
      AffinityRepository affinityRepository,
      InstanceRepository instanceRepository,
      AuditService auditService,
      PlacementProperties properties) {
    this.affinityRepository = affinityRepository;
    this.instanceRepository = instanceRepository;
    this.auditService = auditService;
    this.properties = properties;
  }

  public AffinityEntity lookup(String tenantId, String clientId, String category) {
    if (tenantId == null || clientId == null) {
      return null;
    }
    return affinityRepository
        .findByTenantIdAndClientIdAndCategory(tenantId, clientId, category)
        .filter(this::notExpired)
        .orElse(null);
  }

  public void remember(
      String tenantId, String clientId, String category, String instanceName, String operator) {
    if (tenantId == null || clientId == null || instanceName == null) {
      return;
    }
    InstanceEntity instance =
        instanceRepository
            .findByCategoryAndName(category, instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "placed instance "
                            + category
                            + "/"
                            + instanceName
                            + " disappeared before affinity remember (manual row deletion?)"));
    AffinityEntity entity =
        affinityRepository
            .findByTenantIdAndClientIdAndCategory(tenantId, clientId, category)
            .orElseGet(AffinityEntity::new);

    PreviousSnapshot previous =
        notExpired(entity)
            ? new PreviousSnapshot(entity.getInstanceName(), entity.getSite())
            : null;
    entity.setTenantId(tenantId);
    entity.setClientId(clientId);
    entity.setCategory(category);
    entity.setAgentId(instance.getAgentId());
    entity.setInstanceName(instanceName);
    entity.setSite(instance.getSite());
    entity.setUpdatedAt(Instant.now());
    affinityRepository.save(entity);
    auditRewrites(
        tenantId, clientId, category, previous, instanceName, instance.getSite(), operator);
    if (log.isDebugEnabled()) {
      log.debug(
          "[placement] affinity remember tenant={}, client={}, category={}, instance={}, site={}",
          tenantId,
          clientId,
          category,
          instanceName,
          instance.getSite());
    }
  }

  private boolean notExpired(AffinityEntity entity) {
    Instant cutoff = Instant.now().minus(properties.getAffinityTtl());
    return entity.getUpdatedAt() != null && entity.getUpdatedAt().isAfter(cutoff);
  }

  public int deleteExpiredBefore(Instant cutoff) {
    return affinityRepository.deleteByUpdatedAtBefore(cutoff);
  }

  private record PreviousSnapshot(String instanceName, String site) {}

  private void auditRewrites(
      String tenantId,
      String clientId,
      String category,
      PreviousSnapshot previous,
      String newInstance,
      String newSite,
      String operator) {
    if (previous == null) {
      return;
    }
    boolean instanceChanged = !previous.instanceName().equals(newInstance);
    boolean siteChanged = !Objects.equals(previous.site(), newSite);
    if (instanceChanged) {
      Map<String, Object> detail = baseDetail(tenantId, clientId, category);
      detail.put("oldInstance", previous.instanceName());
      detail.put("newInstance", newInstance);
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.AFFINITY_REBIND)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .category(category)
              .operator(operator)
              .triggerSource(TriggerSource.API)
              .resourceName(newInstance)
              .detailJson(JSON.writeValueAsString(detail))
              .build());
    }
    if (siteChanged) {
      Map<String, Object> detail = baseDetail(tenantId, clientId, category);
      detail.put("fromSite", previous.site());
      detail.put("toSite", newSite);
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.TENANT_SITE_SWITCH)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .category(category)
              .operator(operator)
              .triggerSource(TriggerSource.API)
              .resourceName(newInstance)
              .detailJson(JSON.writeValueAsString(detail))
              .build());
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Object> baseDetail(String tenantId, String clientId, String category) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("tenantId", tenantId);
    detail.put("clientId", clientId);
    detail.put("category", category);
    return detail;
  }
}
