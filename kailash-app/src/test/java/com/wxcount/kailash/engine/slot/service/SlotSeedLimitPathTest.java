/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotSeedLimitPathTest {

  private static final String CATEGORY = "engine-test";
  private SlotService service;
  private SlotRepository slots;
  private SlotDriver driver;
  private InstanceService instances;

  @BeforeEach
  void setUp() {
    slots = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    instances = mock(InstanceService.class);
    when(instances.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn(CATEGORY, "seed-limit-instance"));
    when(instances.findInstance(CATEGORY, "seed-limit-instance"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow(CATEGORY, "seed-limit-instance")));
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxBytes(1);
    SeedLimitValidator validator =
        new SeedLimitValidator(
            properties,
            JsonMapper.builder()
                .registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class)
                .build());
    service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slots,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment()
                    .withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            mock(org.springframework.beans.factory.ObjectProvider.class),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver,
            validator);
  }

  @Test
  void acquireRejectsBeforePlacementAndDriver() {
    AcquireRequest request =
        new AcquireRequest(new EngineTestSlotSpec(CATEGORY, new EngineTestSeedSpec(false)));
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    request, "owner", null, new PlacementIdentity(null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=")
        .hasMessageContaining("limit=1")
        .hasMessageNotContaining("empty");
    verify(instances, never()).selectAndLock(any(), any(), any(), any(), any());
    verify(driver, never()).acquire(any());
  }

  @Test
  void provisionRejectsBeforeTransitionAndDriver() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("seed-limit-slot");
    slot.setCategory(CATEGORY);
    slot.setStatus(SlotStatus.ALLOCATED);
    slots.save(slot);
    ProvisionRequest request = new ProvisionRequest(new EngineTestSeedSpec(false));

    assertThatThrownBy(() -> service.claimProvisioning(slot, request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=")
        .hasMessageContaining("limit=1");
    assertThat(slots.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
    verify(driver, never()).provision(any(), any());
  }
}
