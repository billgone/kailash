/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.tenant.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.repository.TenantRepository;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class TenantRegistryService {

  public static final String DEFAULT_TENANT_ID = "tenant-default";

  private static final int SITE_NAME_MAX_LENGTH = 64;

  private static final ObjectMapper JSON = new ObjectMapper();

  private final TenantRepository tenantRepository;

  public TenantRegistryService(TenantRepository tenantRepository) {
    this.tenantRepository = tenantRepository;
  }

  public boolean isRegistered(String tenantId) {
    return tenantId != null && tenantRepository.existsByTenantId(tenantId);
  }

  public Optional<TenantEntity> find(String tenantId) {
    return tenantRepository.findByTenantId(tenantId);
  }

  public Optional<TenantEntity> findForUpdate(String tenantId) {
    return tenantRepository.findByTenantIdForUpdate(tenantId);
  }

  public List<TenantEntity> list() {
    return tenantRepository.findAll().stream()
        .sorted(Comparator.comparing(TenantEntity::getTenantId))
        .toList();
  }

  public TenantEntity create(
      String tenantId,
      List<String> sitePriority,
      boolean providerFallback,
      Integer providerSlotQuota) {
    String normalizedId = tenantId == null ? null : tenantId.trim();
    if (normalizedId == null || normalizedId.isEmpty()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "tenantId must not be blank");
    }
    if (tenantRepository.existsByTenantId(normalizedId)) {
      throw new ConflictException(
          KailashErrorCode.TENANT_ALREADY_EXISTS, "tenant " + normalizedId + " already exists");
    }
    TenantEntity entity = new TenantEntity();
    entity.setTenantId(normalizedId);
    entity.setSitePriority(normalizeSitePriority(sitePriority));
    entity.setProviderFallback(providerFallback);
    entity.setProviderSlotQuota(providerSlotQuota);
    Instant now = Instant.now();
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    return tenantRepository.save(entity);
  }

  public TenantEntity updatePolicy(
      String tenantId,
      List<String> sitePriority,
      boolean providerFallback,
      Integer providerSlotQuota) {
    String serialized = normalizeSitePriority(sitePriority);

    String normalizedId = tenantId == null ? null : tenantId.trim();
    TenantEntity entity =
        tenantRepository
            .findByTenantId(normalizedId)
            .orElseThrow(() -> new NotFoundException(KailashErrorCode.TENANT_NOT_FOUND));
    entity.setSitePriority(serialized);
    entity.setProviderFallback(providerFallback);
    entity.setProviderSlotQuota(providerSlotQuota);
    entity.setUpdatedAt(Instant.now());
    return tenantRepository.save(entity);
  }

  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  public List<String> parseSitePriority(String tenantId, String sitePriority) {
    if (sitePriority == null || sitePriority.isBlank()) {
      return null;
    }
    try {
      List<String> sites = JSON.readValue(sitePriority, List.class);
      return sites == null ? null : List.copyOf(sites);
    } catch (RuntimeException e) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "ka_tenant.site_priority for tenant "
              + tenantId
              + " is not a JSON string array: "
              + sitePriority,
          e);
    }
  }

  private String normalizeSitePriority(List<String> sitePriority) {
    if (sitePriority == null || sitePriority.isEmpty()) {
      return null;
    }
    List<String> trimmed =
        sitePriority.stream().map(site -> site == null ? "" : site.trim()).toList();
    for (String site : trimmed) {
      if (site.isEmpty()) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "sitePriority elements must be non-blank");
      }
      if (site.length() > SITE_NAME_MAX_LENGTH) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "sitePriority element exceeds " + SITE_NAME_MAX_LENGTH + " chars: " + site);
      }
    }
    if (new LinkedHashSet<>(trimmed).size() != trimmed.size()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "sitePriority must not contain duplicates");
    }
    return JSON.writeValueAsString(trimmed);
  }
}
