/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.tenant.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.repository.TenantRepository;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantRegistryServiceTest {

  private static final String TENANT = "tenant-a";

  @Mock private TenantRepository tenantRepository;

  private TenantRegistryService service;

  @BeforeEach
  void setUp() {
    service = new TenantRegistryService(tenantRepository);
  }

  @Test
  @DisplayName(
      "create: tenantId trimmed, sitePriority element-wise trimmed then serialized to a JSON array string, both timestamps written")
  void createTrimsIdAndNormalizesSitePriority() {
    when(tenantRepository.existsByTenantId(TENANT)).thenReturn(false);
    when(tenantRepository.save(any(TenantEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    TenantEntity created =
        service.create(" " + TENANT + " ", List.of(" site-main ", "site-dr"), true, 5);

    assertThat(created.getTenantId()).as("tenantId should be trimmed").isEqualTo(TENANT);
    assertThat(created.getSitePriority())
        .as("sitePriority should be element-wise trimmed and stored as a JSON array string")
        .isEqualTo("[\"site-main\",\"site-dr\"]");
    assertThat(created.isProviderFallback()).isTrue();
    assertThat(created.getProviderSlotQuota()).isEqualTo(5);
    assertThat(created.getCreatedAt())
        .as("both create/update timestamps should be set")
        .isNotNull();
    assertThat(created.getUpdatedAt()).isNotNull();
  }

  @Test
  @DisplayName("create: blank tenantId -> 400, and no existence query is touched")
  void createBlankTenantIdThrows400() {
    assertThatThrownBy(() -> service.create("   ", null, true, null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("blank");

    verify(tenantRepository, never()).existsByTenantId( any());

  }

  @Test
  @DisplayName(
      "create: collision with an existing primary key -> 409 TENANT_ALREADY_EXISTS, no row written")
  void createDuplicateTenantThrows409() {
    when(tenantRepository.existsByTenantId(TENANT)).thenReturn(true);

    assertThatThrownBy(() -> service.create(TENANT, null, true, null))
        .isInstanceOf(ConflictException.class)
        .satisfies(
            e ->
                assertThat(((ConflictException) e).getErrorCode())
                    .isEqualTo(KailashErrorCode.TENANT_ALREADY_EXISTS));

    verify(tenantRepository, never()).save(any());

  }

  @Test
  @DisplayName(
      "create invalid-sitePriority matrix: blank elements (including null/empty-string elements) and duplicates -> 400")
  void createInvalidSitePriorityVariantsThrow400() {
    when(tenantRepository.existsByTenantId(any())).thenReturn(false);

    assertThatThrownBy(() -> service.create(TENANT, List.of(" ", "site-main"), true, null))
        .as("a blank element should get 400")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("non-blank");
    assertThatThrownBy(() -> service.create(TENANT, List.of("site-main", ""), true, null))
        .as("an empty-string element should get 400")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("non-blank");
    assertThatThrownBy(() -> service.create(TENANT, List.of("site-main", "site-main"), true, null))
        .as("a duplicate element should get 400")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("duplicates");
  }

  @Test
  @DisplayName(
      "create sitePriority over 64 chars -> 400 (column width limit; a config error that can never match)")
  void createOverlongSiteNameThrows400() {
    when(tenantRepository.existsByTenantId(any())).thenReturn(false);

    assertThatThrownBy(() -> service.create(TENANT, List.of("s".repeat(65)), true, null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("64");
  }

  @Test
  @DisplayName(
      "create: sitePriority null and an empty list share the 'no site filtering' semantics -> stored as null")
  void createNullOrEmptyEntriesMeansNoSiteFilter() {
    when(tenantRepository.existsByTenantId(any())).thenReturn(false);
    when(tenantRepository.save(any(TenantEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    assertThat(service.create(TENANT, null, true, null).getSitePriority())
        .as("null = no site filtering")
        .isNull();
    assertThat(service.create(TENANT, List.of(), true, null).getSitePriority())
        .as("an empty list shares the null semantics")
        .isNull();
  }

  @Test
  @DisplayName(
      "updatePolicy: all three fields fully replaced + updatedAt refreshed (full-replace semantics)")
  void updatePolicyReplacesAllFields() {
    Instant before = Instant.now().minusSeconds(60);
    TenantEntity existing = row(TENANT, "[\"site-old\"]", true, 9, before, before);
    when(tenantRepository.findByTenantId(TENANT)).thenReturn(Optional.of(existing));
    when(tenantRepository.save(any(TenantEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    TenantEntity updated = service.updatePolicy(TENANT, List.of("site-dr"), false, 3);

    assertThat(updated.getSitePriority()).isEqualTo("[\"site-dr\"]");
    assertThat(updated.isProviderFallback()).isFalse();
    assertThat(updated.getProviderSlotQuota()).isEqualTo(3);
    assertThat(updated.getUpdatedAt())
        .as("updatedAt should be refreshed to this round's time")
        .isAfter(before);
  }

  @Test
  @DisplayName("updatePolicy: unregistered tenant -> 404 TENANT_NOT_FOUND")
  void updatePolicyUnknownTenantThrows404() {
    when(tenantRepository.findByTenantId(TENANT)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.updatePolicy(TENANT, null, true, null))
        .isInstanceOf(NotFoundException.class)
        .satisfies(
            e ->
                assertThat(((NotFoundException) e).getErrorCode())
                    .isEqualTo(KailashErrorCode.TENANT_NOT_FOUND));
  }

  @Test
  @DisplayName(
      "updatePolicy: invalid sitePriority precedes the existence check -- unknown tenant + invalid site -> 400 (not 404)")
  void updatePolicyValidationTakesPrecedenceOver404() {
    assertThatThrownBy(() -> service.updatePolicy(TENANT, List.of(" "), true, null))
        .as("a 400 parameter error takes precedence over 404")
        .isInstanceOf(BadRequestException.class);

    verify(tenantRepository, never()).findByTenantId( any());

  }

  @Test
  @DisplayName(
      "updatePolicy: a trimmed tenantId hits (same normalization as create -- a path parameter may carry surrounding whitespace)")
  void updatePolicyTrimsTenantIdBeforeLookup() {
    TenantEntity existing = row(TENANT, "[\"site-main\"]", true, 5, Instant.now(), Instant.now());
    when(tenantRepository.findByTenantId(TENANT)).thenReturn(Optional.of(existing));
    when(tenantRepository.save(any(TenantEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    assertThat(service.updatePolicy(" " + TENANT + " ", null, true, null).getTenantId())
        .as("the trimmed tenantId should hit the registry's primary-key row")
        .isEqualTo(TENANT);
  }

  @Test
  @DisplayName(
      "updatePolicy: sitePriority null = clear site filtering (the clearing leg of full-replace semantics)")
  void updatePolicyNullSitePriorityClearsFilter() {
    Instant before = Instant.now();
    TenantEntity existing = row(TENANT, "[\"site-main\"]", true, 5, before, before);
    when(tenantRepository.findByTenantId(TENANT)).thenReturn(Optional.of(existing));
    when(tenantRepository.save(any(TenantEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    assertThat(service.updatePolicy(TENANT, null, true, null).getSitePriority()).isNull();
  }

  @Test
  @DisplayName("parseSitePriority: null and a blank string -> null (unset)")
  void parseSitePriorityNullOrBlankReturnsNull() {
    assertThat(service.parseSitePriority(TENANT, null)).isNull();
    assertThat(service.parseSitePriority(TENANT, "   ")).isNull();
  }

  @Test
  @DisplayName("parseSitePriority: a valid JSON array string -> the site sequence")
  void parseSitePriorityValidJsonReturnsList() {
    assertThat(service.parseSitePriority(TENANT, "[\"site-a\",\"site-b\"]"))
        .containsExactly("site-a", "site-b");
  }

  @Test
  @DisplayName(
      "parseSitePriority: a non-JSON-array string (an ops-broken state from bypassing validation)"
          + " -> 500 internal error, no silent degradation, message carries the tenantId")
  void parseSitePriorityMalformedJsonFailsFast() {
    assertThatThrownBy(() -> service.parseSitePriority(TENANT, "not-json"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("site_priority")
        .hasMessageContaining(TENANT);
  }

  @Test
  @DisplayName("list: returned ascending by tenantId (a stable order for list display)")
  void listSortedByTenantIdAsc() {
    when(tenantRepository.findAll())
        .thenReturn(
            List.of(
                row("tenant-c", null, true, null, null, null),
                row("tenant-a", null, true, null, null, null),
                row("tenant-b", null, true, null, null, null)));

    assertThat(service.list())
        .extracting(TenantEntity::getTenantId)
        .containsExactly("tenant-a", "tenant-b", "tenant-c");
  }

  private static TenantEntity row(
      String tenantId,
      String sitePriority,
      boolean providerFallback,
      Integer quota,
      Instant createdAt,
      Instant updatedAt) {
    TenantEntity entity = new TenantEntity();
    entity.setTenantId(tenantId);
    entity.setSitePriority(sitePriority);
    entity.setProviderFallback(providerFallback);
    entity.setProviderSlotQuota(quota);
    entity.setCreatedAt(createdAt);
    entity.setUpdatedAt(updatedAt);
    return entity;
  }
}
