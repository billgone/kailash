/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryServiceTest {

  @JsonTypeName("fake-cat")
  static class FakeSpec extends SlotSpec {
    @Override
    public String category() {
      return "fake-cat";
    }

    @Override
    public String resourceName(String slotId) {
      return "fake-" + slotId;
    }
  }

  static class FakeSpecModule implements SpecModule {
    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return FakeSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return FakeConnection.class;
    }

    @Override
    public java.util.Map<String, String> urlsOf(
        ResourceConnection connection, com.wxcount.kailash.sdk.dto.SlotCredentials credentials) {
      return java.util.Map.of();
    }

    @Override
    public String description() {
      return "Test fake module (fake-cat): for the listCategories five-source merge UTs, no real resource semantics.";
    }

    @Override
    public String usage() {
      return "Only for CategoryService UTs; cannot be acquired.";
    }
  }

  @JsonTypeName("fake-cat")
  static class FakeConnection extends ResourceConnection {
    @Override
    public String category() {
      return "fake-cat";
    }
  }

  private SpecModuleRegistry specModules;
  private CategoryEnablement enablement;
  private InstanceService instanceService;
  private SlotRepository slotRepository;
  private CategoryService service;

  @BeforeEach
  void setUp() {
    specModules = mock(SpecModuleRegistry.class);
    enablement = mock(CategoryEnablement.class);
    instanceService = mock(InstanceService.class);
    slotRepository = mock(SlotRepository.class);
    service = new CategoryService(specModules, instanceService, enablement, slotRepository);
  }

  @Test
  @DisplayName(
      "listCategories: registered instances -> merges counts (instance/healthy) + capacity (totalCapacity/totalUsed)")
  void listCategories_mergesDriverEnablementAndCapacity() {
    when(specModules.data()).thenReturn(List.of(new FakeSpecModule()));
    when(instanceService.supportedVersionsOf("fake-cat")).thenReturn(Optional.of(List.of("18")));
    when(enablement.isEnabled("fake-cat")).thenReturn(true);

    when(instanceService.list("fake-cat", null))
        .thenReturn(
            List.of(
                new InstanceDescriptor(
                    "pg-1", "fake-cat", "18", "http://fake-cat:5432", null, false, 1L, 4, null),
                new InstanceDescriptor(
                    "pg-2", "fake-cat", "18", "http://fake-cat:5432", null, true, 2L, 2, null)));
    when(slotRepository.countByCategory("fake-cat")).thenReturn(3L);

    List<CategoryInfo> out = service.listCategories(null);

    verify(instanceService).list("fake-cat", null);

    assertThat(out).hasSize(1);
    CategoryInfo info = out.get(0);
    assertThat(info.category()).isEqualTo("fake-cat");
    assertThat(info.specType()).isEqualTo(FakeSpec.class.getName());
    assertThat(info.supportedVersions()).containsExactly("18");

    assertThat(info.sdkVersion()).isNull();
    assertThat(info.enabled()).isTrue();
    assertThat(info.instanceCount()).isEqualTo(2);
    assertThat(info.healthyCount()).isEqualTo(1);
    assertThat(info.totalCapacity()).isEqualTo(6);
    assertThat(info.totalUsed()).isEqualTo(3L);
  }

  @Test
  @DisplayName(
      "listCategories: tenantFilter passed through to instance listing (per-requester counts scope)")
  void listCategories_passesTenantFilter() {
    when(specModules.data()).thenReturn(List.of(new FakeSpecModule()));
    when(instanceService.supportedVersionsOf("fake-cat")).thenReturn(Optional.of(List.of("18")));
    when(enablement.isEnabled("fake-cat")).thenReturn(true);
    when(instanceService.list("fake-cat", "tenant-a")).thenReturn(List.of());
    when(slotRepository.countByCategory("fake-cat")).thenReturn(0L);

    List<CategoryInfo> out = service.listCategories("tenant-a");

    assertThat(out).hasSize(1);
    assertThat(out.get(0).instanceCount()).isZero();

    verify(instanceService).list("fake-cat", "tenant-a");
  }

  @Test
  @DisplayName(
      "listCategories: no registered instance -> empty supportedVersions + zero instance counts, no throw")
  void listCategories_noRegisteredInstance_degrades() {
    when(specModules.data()).thenReturn(List.of(new FakeSpecModule()));
    when(instanceService.supportedVersionsOf("fake-cat")).thenReturn(Optional.empty());
    when(instanceService.list("fake-cat", null)).thenReturn(List.of());
    when(enablement.isEnabled("fake-cat")).thenReturn(false);
    when(slotRepository.countByCategory("fake-cat")).thenReturn(0L);

    List<CategoryInfo> out = service.listCategories(null);

    assertThat(out).hasSize(1);
    CategoryInfo info = out.get(0);
    assertThat(info.supportedVersions()).isEmpty();
    assertThat(info.sdkVersion()).isNull();
    assertThat(info.enabled()).isFalse();

    assertThat(info.instanceCount()).isZero();
    assertThat(info.healthyCount()).isZero();
    assertThat(info.totalCapacity()).isZero();
    assertThat(info.totalUsed()).isZero();
  }

  @Test
  @DisplayName("requireKnown: unknown category -> 404 CATEGORY_NOT_FOUND; known -> passes")
  void requireKnown_unknownVsKnown() {
    when(specModules.byCategory("no-such")).thenReturn(Optional.empty());
    when(specModules.byCategory("fake-cat")).thenReturn(Optional.of(new FakeSpecModule()));

    assertThatThrownBy(() -> service.requireKnown("no-such"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));
    assertThatCode(() -> service.requireKnown("fake-cat")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("countActiveSlots: delegates to repository countByCategory")
  void countActiveSlots_delegatesToRepository() {
    when(slotRepository.countByCategory("fake-cat")).thenReturn(7L);

    assertThat(service.countActiveSlots("fake-cat")).isEqualTo(7L);
  }
}
