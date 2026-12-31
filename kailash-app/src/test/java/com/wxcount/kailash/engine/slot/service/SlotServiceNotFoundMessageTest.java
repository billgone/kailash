/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService.SweeperReclaim;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotServiceNotFoundMessageTest {

  private static final String SLOT_ID = "slot-V1StGXR8_Z5jdHi6B-myT";

  private static final Instant RECLAIMED_AT = Instant.parse("2026-11-24T01:26:16Z");

  @Mock SlotDriver driver;
  @Mock SlotRepository slotRepository;
  @Mock SnapshotRepository snapshotRepository;
  @Mock CategoryEnablement enablement;
  @Mock SlotTimeoutProperties timeoutProperties;
  @Mock InstanceService instanceService;
  @Mock InstanceRepository instanceRepository;
  @Mock Environment environment;
  @Mock AuditService auditService;
  @Mock ObjectProvider<RelayLifecycle> relayLifecycleProvider;
  @Mock AuditQueryService auditQueryService;

  private SlotService service;

  @BeforeEach
  void setUp() {
    service =
        new SlotService(
            engineTestSpecModules(),
            slotRepository,
            snapshotRepository,
            SnapshotStoreProviders.empty(),
            enablement,
            timeoutProperties,
            instanceService,
            instanceRepository,
            mock(CredentialGroupRepository.class),
            environment,
            auditService,
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            relayLifecycleProvider,
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            auditQueryService,
            slot -> driver);
  }

  private static SpecModuleRegistry engineTestSpecModules() {
    return new SpecModuleRegistry(List.of(new EngineTestSpecModule()));
  }

  @Test
  void malformedId_plainMessageZeroAuditQueries() {
    NotFoundException thrown = service.slotNotFound("garbage");

    assertThat(thrown.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_NOT_FOUND);
    assertThat(thrown.getMessage()).isEqualTo("slot not found: garbage");
    verifyNoInteractions(auditQueryService);
  }

  @Test
  void nullSlotId_plainMessageZeroAuditQueries() {
    NotFoundException thrown = service.slotNotFound(null);

    assertThat(thrown.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_NOT_FOUND);
    assertThat(thrown.getMessage()).isEqualTo("slot not found: null");
    verifyNoInteractions(auditQueryService);
  }

  @Test
  void reclaimExpired_ttlTierMessageVerbatim() {
    when(auditQueryService.sweeperReclaimOf(SLOT_ID))
        .thenReturn(
            Optional.of(new SweeperReclaim(RECLAIMED_AT, Instant.parse("2026-11-23T16:26:16Z"))));

    NotFoundException thrown = service.slotNotFound(SLOT_ID);

    assertThat(thrown.getMessage())
        .isEqualTo(
            "slot not found: "
                + SLOT_ID
                + "; slot expired (TTL) and was reclaimed by the sweeper at "
                + RECLAIMED_AT
                + "; acquire a new slot (TTL is set by acquire timeoutSeconds)");
  }

  @Test
  void reclaimNotExpired_neutralTierMessageVerbatim() {
    when(auditQueryService.sweeperReclaimOf(SLOT_ID))
        .thenReturn(
            Optional.of(new SweeperReclaim(RECLAIMED_AT, Instant.parse("2026-11-24T02:26:16Z"))));

    NotFoundException thrown = service.slotNotFound(SLOT_ID);

    assertThat(thrown.getMessage())
        .isEqualTo(
            "slot not found: "
                + SLOT_ID
                + "; a release was in flight and the sweeper completed the reclaim at "
                + RECLAIMED_AT
                + "; acquire a new slot if still needed");
  }

  @Test
  void reclaimExpiresAtNull_neutralTierMessageVerbatim() {
    when(auditQueryService.sweeperReclaimOf(SLOT_ID))
        .thenReturn(Optional.of(new SweeperReclaim(RECLAIMED_AT, null)));

    assertThat(service.slotNotFound(SLOT_ID).getMessage())
        .isEqualTo(
            "slot not found: "
                + SLOT_ID
                + "; a release was in flight and the sweeper completed the reclaim at "
                + RECLAIMED_AT
                + "; acquire a new slot if still needed");
  }

  @Test
  void noReclaimRow_plainMessageVerbatim() {
    when(auditQueryService.sweeperReclaimOf(SLOT_ID)).thenReturn(Optional.empty());

    assertThat(service.slotNotFound(SLOT_ID).getMessage()).isEqualTo("slot not found: " + SLOT_ID);
  }

  @Test
  void requireClaimable_slotMissing_throwsNotFoundWithTtlTierMessage() {
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.empty());
    when(auditQueryService.sweeperReclaimOf(SLOT_ID))
        .thenReturn(
            Optional.of(new SweeperReclaim(RECLAIMED_AT, Instant.parse("2026-11-23T16:26:16Z"))));

    assertThatThrownBy(() -> service.requireClaimable(SLOT_ID, SlotStatus.ALLOCATED))
        .isInstanceOf(NotFoundException.class)
        .hasMessage(
            "slot not found: "
                + SLOT_ID
                + "; slot expired (TTL) and was reclaimed by the sweeper at "
                + RECLAIMED_AT
                + "; acquire a new slot (TTL is set by acquire timeoutSeconds)");
  }
}
