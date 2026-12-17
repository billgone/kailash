/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.config.PluginManifestReader;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.SpecFieldDoc;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CategoryService {

  private final SpecModuleRegistry specModules;
  private final InstanceService instanceService;
  private final CategoryEnablement enablement;
  private final SlotRepository slotRepository;

  public CategoryService(
      SpecModuleRegistry specModules,
      InstanceService instanceService,
      CategoryEnablement enablement,
      SlotRepository slotRepository) {
    this.specModules = specModules;
    this.instanceService = instanceService;
    this.enablement = enablement;
    this.slotRepository = slotRepository;
  }

  public List<CategoryInfo> listCategories(String tenantFilter) {
    return specModules.data().stream()
        .map(m -> assembleCategory(SpecModuleRegistry.typeName(m.slotSpecType()), m, tenantFilter))
        .toList();
  }

  private CategoryInfo assembleCategory(String category, SpecModule module, String tenantFilter) {
    List<String> versions = instanceService.supportedVersionsOf(category).orElse(List.of());
    List<InstanceDescriptor> instances = instanceService.list(category, tenantFilter);
    return new CategoryInfo(
        category,
        module.slotSpecType().getName(),
        versions,
        sdkVersionOf(module),
        enablement.isEnabled(category),
        instances.size(),
        (int) instances.stream().filter(InstanceDescriptor::healthy).count(),
        instances.stream().mapToInt(InstanceDescriptor::capacity).sum(),
        slotRepository.countByCategory(category));
  }

  public CategoryDetail getCategoryDetail(String category, String tenantFilter) {
    SpecModule module =
        specModules
            .byCategory(category)
            .orElseThrow(
                () ->
                    new NotFoundException(
                        SlotErrorCode.CATEGORY_NOT_FOUND, "unknown category: " + category));
    CategoryInfo info = assembleCategory(category, module, tenantFilter);
    List<SpecFieldDoc> seedFields =
        module.seedSpecType() == null
            ? List.of()
            : SpecFieldIntrospector.introspect(module.seedSpecType());
    return new CategoryDetail(
        info.category(),
        info.specType(),
        info.supportedVersions(),
        info.sdkVersion(),
        info.enabled(),
        info.instanceCount(),
        info.healthyCount(),
        info.totalCapacity(),
        info.totalUsed(),
        SpecFieldIntrospector.introspect(module.slotSpecType()),
        seedFields,
        module.gaugeFields(),
        module.description(),
        module.usage());
  }

  public void requireKnown(String category) {
    if (specModules.byCategory(category).isEmpty()) {
      throw new NotFoundException(
          SlotErrorCode.CATEGORY_NOT_FOUND, "unknown category: " + category);
    }
  }

  public long countActiveSlots(String category) {
    return slotRepository.countByCategory(category);
  }

  public long countHealthyInstances(String category) {
    return instanceService.list(category).stream().filter(InstanceDescriptor::healthy).count();
  }

  private static String sdkVersionOf(SpecModule module) {
    return PluginManifestReader.sdkVersionOf(module.slotSpecType()).orElse(null);
  }
}
