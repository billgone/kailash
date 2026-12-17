/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CategoryFacadeTest {

  private CategoryService categoryService;
  private InstanceService instanceService;
  private CategoryEnablement enablement;
  private CategoryFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "test-root", UserRole.ROOT);
    categoryService = mock(CategoryService.class);
    instanceService = mock(InstanceService.class);
    enablement = mock(CategoryEnablement.class);
    facade =
        new CategoryFacade(
            categoryService,
            instanceService,
            enablement,
            mock(AuditService.class),
            () -> facade);
  }

  @org.junit.jupiter.api.AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName("listCategories: passes requester tenant scope (tenantOf) to CategoryService")
  void listCategories_delegates() {
    List<CategoryInfo> expected = List.of();
    when(categoryService.listCategories(null)).thenReturn(expected);

    assertThat(facade.listCategories()).isSameAs(expected);
    verify(categoryService).listCategories(null);
  }

  @Test
  @DisplayName("listCategories as tenant USER: tenantOf resolves user's tenant, service scoped")
  void listCategories_tenantUserScopesService() {
    AuthContext.set(new AuthContext.CurrentUser("9", "alice", UserRole.USER, "tenant-a"));
    List<CategoryInfo> expected = List.of();
    when(categoryService.listCategories("tenant-a")).thenReturn(expected);

    assertThat(facade.listCategories()).isSameAs(expected);

    verify(categoryService).listCategories("tenant-a");
  }

  @Test
  @DisplayName("getCategoryDetail: passes requester tenant scope (USER may read, no requireRoot)")
  void getCategoryDetail_delegates() {
    var expected =
        new com.wxcount.kailash.sdk.dto.CategoryDetail(
            "fake-cat",
            "com.example.FakeSpec",
            List.of(),
            null,
            true,
            0,
            0,
            0,
            0L,
            List.of(),
            List.of(),
            List.of(),
            "d",
            "u");
    when(categoryService.getCategoryDetail("fake-cat", null)).thenReturn(expected);

    assertThat(facade.getCategoryDetail("fake-cat")).isSameAs(expected);
    verify(categoryService).getCategoryDetail("fake-cat", null);
  }

  @Test
  @DisplayName("enable unknown category -> 404 CATEGORY_NOT_FOUND (requireKnown error propagates)")
  void enable_unknown_throwsNotFound() {
    doThrow(new NotFoundException(SlotErrorCode.CATEGORY_NOT_FOUND, "unknown category: no-such"))
        .when(categoryService)
        .requireKnown("no-such");

    assertThatThrownBy(() -> facade.enable("no-such"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));
  }

  @Test
  @DisplayName("disable unknown category -> 404 CATEGORY_NOT_FOUND (requireKnown error propagates)")
  void disable_unknown_throwsNotFound() {
    doThrow(new NotFoundException(SlotErrorCode.CATEGORY_NOT_FOUND, "unknown category: no-such"))
        .when(categoryService)
        .requireKnown("no-such");

    assertThatThrownBy(() -> facade.disable("no-such"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));
  }

  @Test
  @DisplayName(
      "disable with active slot -> 409 SLOT_STATE_CONFLICT and never flips enabled (count taken after locking all instance rows)")
  void disable_activeSlot_throwsConflictWithoutFlip() {
    when(categoryService.countActiveSlots("fake-cat")).thenReturn(2L);

    assertThatThrownBy(() -> facade.disable("fake-cat"))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));

    verify(instanceService).lockAllForCategory("fake-cat");
    verify(categoryService).countActiveSlots("fake-cat");

    verify(enablement, never()).setEnabled( any(), anyBoolean());

  }

  @Test
  @DisplayName(
      "disable when idle -> locks all instance rows, then counts (0), then setEnabled(false); enable -> setEnabled(true); both idempotent")
  void disable_idle_locksCountsThenFlips_andEnableWritesTrue() {
    when(categoryService.countActiveSlots("fake-cat")).thenReturn(0L);

    facade.disable("fake-cat");

    InOrder order = inOrder(instanceService, categoryService, enablement);
    order.verify(instanceService).lockAllForCategory("fake-cat");
    order.verify(categoryService).countActiveSlots("fake-cat");
    order.verify(enablement).setEnabled("fake-cat", false);

    facade.disable("fake-cat");
    verify(instanceService, org.mockito.Mockito.times(2)).lockAllForCategory("fake-cat");
    verify(enablement, org.mockito.Mockito.times(2)).setEnabled("fake-cat", false);

    facade.enable("fake-cat");
    verify(enablement).setEnabled("fake-cat", true);

    facade.enable("fake-cat");
    verify(enablement, org.mockito.Mockito.times(2)).setEnabled("fake-cat", true);
  }

  @Test
  @DisplayName(
      "lockAllForUpdate failure propagates before any count/flip (acquire holding instance locks blocks disable at the sync point)")
  void disable_lockFailurePropagatesBeforeCount() {

    doThrow(new ConflictException(SlotErrorCode.SLOT_STATE_CONFLICT, "deadlock victim"))
        .when(instanceService)
        .lockAllForCategory("fake-cat");

    assertThatThrownBy(() -> facade.disable("fake-cat")).isInstanceOf(ConflictException.class);

    verify(categoryService, never()).countActiveSlots( any());

    verify(enablement, never()).setEnabled( any(), anyBoolean());

  }

  @Test
  @DisplayName(
      "enable/disable as USER -> 403 forbidden (gate in facade, message verbatim), no dependency touched")
  void enableDisableAsUser403() {
    AuthContext.set("2", "alice", UserRole.USER);

    assertThatThrownBy(() -> facade.enable("fake-cat"))
        .isInstanceOfSatisfying(
            ForbiddenException.class,
            e -> assertThat(e.getMessage()).contains("category enable/disable requires ROOT"));
    assertThatThrownBy(() -> facade.disable("fake-cat"))
        .isInstanceOfSatisfying(
            ForbiddenException.class,
            e -> assertThat(e.getMessage()).contains("category enable/disable requires ROOT"));

    verifyNoInteractions(categoryService, enablement, instanceService);
  }
}
