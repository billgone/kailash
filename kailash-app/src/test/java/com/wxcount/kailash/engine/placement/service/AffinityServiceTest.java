/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.repository.AffinityEntity;
import com.wxcount.kailash.engine.placement.repository.AffinityRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AffinityServiceTest {

  private static final String TENANT = "tenant-a";
  private static final String CLIENT = "client-1";
  private static final String CATEGORY = "mysql";
  private static final String OPERATOR = "it-runner";

  @Mock private AffinityRepository affinityRepository;
  @Mock private InstanceRepository instanceRepository;
  @Mock private AuditService auditService;

  private AffinityService service;

  @BeforeEach
  void setUp() {
    service =
        new AffinityService(
            affinityRepository, instanceRepository, auditService, new PlacementProperties());
  }

  @Test
  @DisplayName(
      "platform-level (tenantId=null) skips the lookup: always returns null and never touches the repository (§6 platform-level affinity skip)")
  void lookupSkipsPlatformRequest() {
    assertThat(service.lookup(null, CLIENT, CATEGORY)).isNull();

    verify(affinityRepository, never()).findByTenantIdAndClientIdAndCategory( any(), any(), any());

  }

  @Test
  @DisplayName(
      "no clientId: always returns null and never touches the repository (no affinity by default)")
  void lookupSkipsMissingClientId() {
    assertThat(service.lookup(TENANT, null, CATEGORY)).isNull();

    verify(affinityRepository, never()).findByTenantIdAndClientIdAndCategory( any(), any(), any());

  }

  @Test
  @DisplayName(
      "unexpired TTL kept: a record with updated_at inside the TTL is returned as-is (the placement-hit input of step 4)")
  void lookupReturnsUnexpiredRecord() {
    AffinityEntity fresh = affinity("inst-a", "site-main", Instant.now());
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(fresh));
    AffinityEntity hit = service.lookup(TENANT, CLIENT, CATEGORY);
    assertThat(hit).isSameAs(fresh);
  }

  @Test
  @DisplayName(
      "expired TTL invalid: a record with updated_at older than 24h is treated as invalid and"
          + " returns null (not deleted -- deletion belongs to the Sweeper)")
  void lookupFiltersExpiredRecord() {
    AffinityEntity stale =
        affinity("inst-a", "site-main", Instant.now().minus(Duration.ofHours(25)));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(stale));
    assertThat(service.lookup(TENANT, CLIENT, CATEGORY)).isNull();

    verify(affinityRepository, never()).deleteByUpdatedAtBefore( any());

  }

  @Test
  @DisplayName(
      "a broken row with a null updatedAt is treated as invalid (defensive: no NPE, no false hit)")
  void lookupFiltersNullUpdatedAt() {
    AffinityEntity broken = affinity("inst-a", "site-main", null);
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(broken));
    assertThat(service.lookup(TENANT, CLIENT, CATEGORY)).isNull();
  }

  @Test
  @DisplayName(
      "platform-level/missing clientId skips the write: remember returns directly (ka_affinity.tenant_id NOT NULL)")
  void rememberSkipsPlatformAndMissingClient() {
    service.remember(null, CLIENT, CATEGORY, "inst-a", OPERATOR);
    service.remember(TENANT, null, CATEGORY, "inst-a", OPERATOR);

    verify(affinityRepository, never()).save(any());

  }

  @Test
  @DisplayName(
      "first write: saves the record and does not audit (neither an affinity hit nor a first write audits, §8)")
  void rememberFirstWriteSavesWithoutAudit() {
    when(instanceRepository.findByCategoryAndName(CATEGORY, "inst-a"))
        .thenReturn(Optional.of(instance("agent-a", "inst-a", "site-main")));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.empty());

    service.remember(TENANT, CLIENT, CATEGORY, "inst-a", OPERATOR);

    ArgumentCaptor<AffinityEntity> saved = ArgumentCaptor.forClass(AffinityEntity.class);
    verify(affinityRepository).save(saved.capture());
    assertThat(saved.getValue().getTenantId()).isEqualTo(TENANT);
    assertThat(saved.getValue().getClientId()).isEqualTo(CLIENT);
    assertThat(saved.getValue().getCategory()).isEqualTo(CATEGORY);
    assertThat(saved.getValue().getAgentId()).isEqualTo("agent-a");
    assertThat(saved.getValue().getInstanceName()).isEqualTo("inst-a");
    assertThat(saved.getValue().getSite()).isEqualTo("site-main");
    assertThat(saved.getValue().getUpdatedAt()).isNotNull();

    verify(auditService, never()).record( any());

  }

  @Test
  @DisplayName(
      "back to the original instance (upsert refresh on re-acquire after release): record alive, instance unchanged, no audit")
  void rememberRewriteSameInstanceRefreshesWithoutAudit() {
    AffinityEntity existing = affinity("inst-a", "site-main", Instant.now());
    when(instanceRepository.findByCategoryAndName(CATEGORY, "inst-a"))
        .thenReturn(Optional.of(instance("agent-a", "inst-a", "site-main")));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(existing));

    service.remember(TENANT, CLIENT, CATEGORY, "inst-a", OPERATOR);

    verify(affinityRepository).save(existing);
    assertThat(existing.getInstanceName()).isEqualTo("inst-a");

    verify(auditService, never()).record( any());

  }

  @Test
  @DisplayName(
      "instance rewrite -> AFFINITY_REBIND: detail contains oldInstance/newInstance and the three common keys")
  void rememberInstanceChangeAuditsRebind() {
    AffinityEntity existing = affinity("inst-a", "site-main", Instant.now());
    when(instanceRepository.findByCategoryAndName(CATEGORY, "inst-b"))
        .thenReturn(Optional.of(instance("agent-b", "inst-b", "site-main")));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(existing));

    service.remember(TENANT, CLIENT, CATEGORY, "inst-b", OPERATOR);

    AuditEventRecord event = capturedAudit(AuditEventType.AFFINITY_REBIND);
    assertThat(event.detailJson())
        .contains("oldInstance")
        .contains("inst-a")
        .contains("newInstance")
        .contains("inst-b")
        .contains(TENANT)
        .contains(CLIENT);
  }

  @Test
  @DisplayName(
      "site rewrite (same instance moves site -- the agent re-registered on another site) ->"
          + " TENANT_SITE_SWITCH: detail contains fromSite/toSite")
  void rememberSiteChangeAuditsSiteSwitch() {
    AffinityEntity existing = affinity("inst-a", "site-old", Instant.now());
    when(instanceRepository.findByCategoryAndName(CATEGORY, "inst-a"))
        .thenReturn(Optional.of(instance("agent-a", "inst-a", "site-new")));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(existing));

    service.remember(TENANT, CLIENT, CATEGORY, "inst-a", OPERATOR);

    AuditEventRecord event = capturedAudit(AuditEventType.TENANT_SITE_SWITCH);
    assertThat(event.detailJson())
        .contains("fromSite")
        .contains("site-old")
        .contains("toSite")
        .contains("site-new");
  }

  @Test
  @DisplayName(
      "previous record expired: first-write semantics of 'expired means invalid' -- the rewrite does not audit (§6)")
  void rememberAfterExpiredPreviousTreatedAsFirstWrite() {
    AffinityEntity stale =
        affinity("inst-a", "site-main", Instant.now().minus(Duration.ofHours(48)));
    when(instanceRepository.findByCategoryAndName(CATEGORY, "inst-b"))
        .thenReturn(Optional.of(instance("agent-b", "inst-b", "site-main")));
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, CLIENT, CATEGORY))
        .thenReturn(Optional.of(stale));

    service.remember(TENANT, CLIENT, CATEGORY, "inst-b", OPERATOR);

    ArgumentCaptor<AffinityEntity> saved = ArgumentCaptor.forClass(AffinityEntity.class);
    verify(affinityRepository).save(saved.capture());

    assertThat(saved.getValue().getTenantId()).isEqualTo(TENANT);
    assertThat(saved.getValue().getClientId()).isEqualTo(CLIENT);
    assertThat(saved.getValue().getCategory()).isEqualTo(CATEGORY);
    assertThat(saved.getValue().getInstanceName()).isEqualTo("inst-b");

    verify(auditService, never()).record( any());

  }

  @Test
  @DisplayName(
      "placed instance row missing (deleted manually between selection and finalize) -> fail-fast"
          + " throws IllegalStateException")
  void rememberFailsFastWhenPlacedInstanceMissing() {
    when(instanceRepository.findByCategoryAndName(anyString(), anyString()))
        .thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.remember(TENANT, CLIENT, CATEGORY, "ghost", OPERATOR))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ghost");
  }

  private static AffinityEntity affinity(String instanceName, String site, Instant updatedAt) {
    AffinityEntity entity = new AffinityEntity();
    entity.setTenantId(TENANT);
    entity.setClientId(CLIENT);
    entity.setCategory(CATEGORY);
    entity.setAgentId("agent-a");
    entity.setInstanceName(instanceName);
    entity.setSite(site);
    entity.setUpdatedAt(updatedAt);
    return entity;
  }

  private static InstanceEntity instance(String agentId, String name, String site) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName(name);
    entity.setAgentId(agentId);
    entity.setSite(site);
    entity.setHealthy(true);
    return entity;
  }

  private AuditEventRecord capturedAudit(AuditEventType expectedType) {
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord event = captor.getValue();
    assertThat(event.eventType()).isEqualTo(expectedType);
    return event;
  }
}
