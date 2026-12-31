/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static com.wxcount.kailash.engine.observability.ElapsedMillisMatchers.elapsedPhaseMillis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SlotFacadeReleaseTest {

  private static final String CATEGORY = "engine-test";

  private SlotRepository slotStore;
  private SlotDriver driver;
  private RelayLifecycle relayLifecycle;
  private KailashMetrics metrics;
  private SlotFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "test-root", UserRole.ROOT);
    slotStore = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    metrics = mock(KailashMetrics.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    relayLifecycle = mock(RelayLifecycle.class);
    facade = buildFacade(d -> {});
  }

  @Test
  void sweeperQueries_delegateExpiredAndStuckRows() {
    SlotEntity expired = new SlotEntity();
    expired.setSlotId("slot-expired");
    expired.setCategory(CATEGORY);
    expired.setStatus(SlotStatus.ALLOCATED);
    expired.setExpiresAt(Instant.now().minusSeconds(1));
    slotStore.save(expired);
    SlotEntity stuck = new SlotEntity();
    stuck.setSlotId("slot-stuck");
    stuck.setCategory(CATEGORY);
    stuck.setStatus(SlotStatus.ALLOCATING);
    stuck.setExpiresAt(Instant.now().plusSeconds(600));
    stuck.setStateChangedAt(Instant.now().minusSeconds(120));
    slotStore.save(stuck);

    assertThat(facade.listExpiredSlots())
        .extracting(SlotEntity::getSlotId)
        .containsExactly("slot-expired");
    assertThat(facade.listStuckTransitional(Duration.ofSeconds(60)))
        .extracting(SlotEntity::getSlotId)
        .containsExactly("slot-stuck");
  }

  private SlotFacade buildFacade(Sleeper sleeper) {
    InstanceService instanceService = mock(InstanceService.class);
    SlotService service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment()
                    .withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            mock(CredentialGroupRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            slot -> driver);
    AtomicReference<SlotFacade> self = new AtomicReference<>();
    SlotFacade built =
        new SlotFacade(
            service,
            instanceService,
            new SlotWaitProperties(),
            sleeper,
            self::get,
            metrics,
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    self.set(built);
    return built;
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName("release: closeSlot BEFORE deprovision, driver called once, row deleted")
  void release_bridgeBeforeDeprovisionAndRowDeleted() {
    String slotId = seedSlot("rel-1", SlotStatus.PROVISIONED, "u1", null);

    facade.release(slotId);

    InOrder inOrder = inOrder(relayLifecycle, driver);
    inOrder.verify(relayLifecycle).closeSlot(slotId, "slot returned");
    inOrder.verify(driver).deprovision(argThat(s -> s != null && slotId.equals(s.slotId())));
    verify(driver, times(1)).deprovision(argThat(s -> s != null && slotId.equals(s.slotId())));
    assertThat(slotStore.findById(slotId)).isEmpty();
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("driver"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("finalize"), eq("success"), elapsedPhaseMillis());
  }

  @Test
  @DisplayName(
      "release deprovision failure: revert leg restores prev status + original exception rethrown")
  void release_deprovisionFailure_revertsToPrevStatusAndRethrows() {
    String slotId = seedSlot("rel-2", SlotStatus.PROVISIONED, "u1", null);
    IllegalStateException infraDown = new IllegalStateException("infra-down");
    doThrow(infraDown).when(driver).deprovision(any(ShellRequest.class));

    assertThatThrownBy(() -> facade.release(slotId)).isSameAs(infraDown);

    SlotEntity row =
        slotStore
            .findById(slotId)
            .orElseThrow(
                () -> new IllegalStateException("row must be kept after revert (kept for retry)"));
    assertThat(row.getStatus())
        .as("revert restores prev status = status before claim")
        .isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus())
        .as("always-null invariant for non-transitional status")
        .isNull();
    verify(relayLifecycle).closeSlot(slotId, "slot returned");
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("driver"), eq("failure"), elapsedPhaseMillis());
    verify(metrics, never()).recordSlotPhase(eq("release"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  @DisplayName(
      "release bridge-close failure: revert leg restores prev status + original exception rethrown")
  void release_bridgeCloseFailure_revertsToPrevStatusAndRethrows() {
    String slotId = seedSlot("rel-2b", SlotStatus.PROVISIONED, "u1", null);
    IllegalStateException bridgeDown = new IllegalStateException("bridge-down");
    doThrow(bridgeDown).when(relayLifecycle).closeSlot(slotId, "slot returned");

    assertThatThrownBy(() -> facade.release(slotId)).isSameAs(bridgeDown);

    SlotEntity row =
        slotStore
            .findById(slotId)
            .orElseThrow(
                () -> new IllegalStateException("row must be kept after revert (kept for retry)"));
    assertThat(row.getStatus())
        .as("revert restores prev status = status before claim")
        .isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus())
        .as("always-null invariant for non-transitional status")
        .isNull();

    verify(driver, never()).deprovision( any( ShellRequest.class));

  }

  @Test
  @DisplayName(
      "release finalize failure: placement/driver success samples + one finalize failure sample")
  void release_finalizeFailure_recordsFinalizeFailureSample() {
    String slotId = seedSlot("rel-2c", SlotStatus.PROVISIONED, "u1", null);
    doAnswer(
            inv -> {

              slotStore.deleteById(slotId);
              return null;
            })
        .when(driver)
        .deprovision(any(ShellRequest.class));

    assertThatThrownBy(() -> facade.release(slotId)).isInstanceOf(NotFoundException.class);

    assertThat(slotStore.findById(slotId)).as("row already deleted").isEmpty();
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("driver"), eq("success"), elapsedPhaseMillis());
    verify(metrics)
        .recordSlotPhase(eq("release"), eq("finalize"), eq("failure"), elapsedPhaseMillis());
    verifyNoMoreInteractions(metrics);
  }

  @Test
  @DisplayName("release as non-owner USER: 403 on claim leg, slot kept")
  void release_nonOwnerUser_forbiddenAndSlotKept() {
    String slotId = seedSlot("rel-3", SlotStatus.ALLOCATED, "u3", null);
    AuthContext.set("2", "alice", UserRole.USER);
    Sleeper sleeper = mock(Sleeper.class);
    SlotFacade nonRetrying = buildFacade(sleeper);

    assertThatThrownBy(() -> nonRetrying.release(slotId))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("belongs to another user");

    assertThat(slotStore.findById(slotId)).isPresent();

    verify(driver, never()).deprovision( any( ShellRequest.class));

    verify(metrics, times(1))
        .recordSlotPhase(eq("release"), eq("placement"), eq("failure"), elapsedPhaseMillis());
    verifyNoInteractions(sleeper);
    verify(metrics, never()).recordSlotPhase(eq("release"), eq("driver"), anyString(), anyLong());
    verify(metrics, never()).recordSlotPhase(eq("release"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  @DisplayName("release by ROOT non-owner: allowed (sweeper/system reclaim channel)")
  void release_byRootNonOwner_allowed() {
    String slotId = seedSlot("rel-4", SlotStatus.ALLOCATED, "u3", null);
    AuthContext.set("1", "root", UserRole.ROOT);

    facade.release(slotId);

    assertThat(slotStore.findById(slotId)).isEmpty();
  }

  @Test
  @DisplayName("release on transitional slot (PROVISIONING): 409 SLOT_TRANSITIONAL, row untouched")
  void release_claimOnTransitionalSlot_throws409() throws InterruptedException {
    String slotId = seedSlot("rel-5", SlotStatus.PROVISIONING, "u1", SlotStatus.ALLOCATED);
    Sleeper sleeper = mock(Sleeper.class);
    SlotFacade retrying = buildFacade(sleeper);

    assertThatThrownBy(() -> retrying.release(slotId))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));

    SlotEntity row = slotStore.findById(slotId).orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.PROVISIONING);
    assertThat(row.getPrevStatus()).isEqualTo(SlotStatus.ALLOCATED);

    verify(driver, never()).deprovision( any( ShellRequest.class));

    verify(metrics, times(3))
        .recordSlotPhase(eq("release"), eq("placement"), eq("failure"), elapsedPhaseMillis());
    verify(sleeper, times(2)).sleep(Duration.ofSeconds(5));

    verify(metrics, never())
        .recordSlotPhase(eq("release"), eq("placement"), eq("success"), anyLong());
    verify(metrics, never()).recordSlotPhase(eq("release"), eq("driver"), anyString(), anyLong());
    verify(metrics, never()).recordSlotPhase(eq("release"), eq("finalize"), anyString(), anyLong());
  }

  @Test
  @DisplayName("release claim transitional: retry succeeds after rival leg commits within backoff")
  void release_claimTransitional_retrySucceedsAfterRivalCommits() {
    String slotId = seedSlot("rel-5b", SlotStatus.RELEASING, "1", SlotStatus.ALLOCATED);
    AtomicBoolean rivalCommitted = new AtomicBoolean(false);
    SlotFacade retrying =
        buildFacade(
            sleeper -> {
              if (!rivalCommitted.getAndSet(true)) {

                SlotEntity row = slotStore.findById(slotId).orElseThrow();
                row.setStatus(SlotStatus.ALLOCATED);
                slotStore.save(row);
              }
            });

    retrying.release(slotId);

    verify(driver, times(1)).deprovision(argThat(s -> s != null && slotId.equals(s.slotId())));
    assertThat(slotStore.findById(slotId)).as("row deleted after healed retry").isEmpty();
  }

  @Test
  @DisplayName(
      "release claim retry interrupted during backoff: interrupt restored + last 409 thrown")
  void release_claimRetryInterrupted_throwsTransitionalAndRestoresInterrupt() {
    String slotId = seedSlot("rel-5c", SlotStatus.RELEASING, "1", SlotStatus.ALLOCATED);
    SlotFacade interrupted =
        buildFacade(
            sleeper -> {
              throw new InterruptedException("shutdown");
            });

    assertThatThrownBy(() -> interrupted.release(slotId))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));

    assertThat(Thread.interrupted()).as("interrupt flag restored for caller").isTrue();
    assertThat(slotStore.findById(slotId).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.RELEASING);

    verify(driver, never()).deprovision( any( ShellRequest.class));

    verify(metrics, times(1))
        .recordSlotPhase(eq("release"), eq("placement"), eq("failure"), elapsedPhaseMillis());
    verifyNoMoreInteractions(metrics);
  }

  @Test
  @DisplayName(
      "release claim transitional: failure sample precedes backoff sleep, success sample follows it")
  void release_claimTransitional_failureSampleBeforeBackoffSleepAndSuccessSampleAfter()
      throws InterruptedException {
    String slotId = seedSlot("rel-5d", SlotStatus.RELEASING, "1", SlotStatus.ALLOCATED);
    AtomicBoolean rivalCommitted = new AtomicBoolean(false);
    Sleeper sleeper = mock(Sleeper.class);
    doAnswer(
            inv -> {
              if (!rivalCommitted.getAndSet(true)) {

                SlotEntity row = slotStore.findById(slotId).orElseThrow();
                row.setStatus(SlotStatus.ALLOCATED);
                slotStore.save(row);
              }
              return null;
            })
        .when(sleeper)
        .sleep(Duration.ofSeconds(5));
    SlotFacade retrying = buildFacade(sleeper);

    retrying.release(slotId);

    InOrder inOrder = inOrder(metrics, sleeper);
    inOrder
        .verify(metrics)
        .recordSlotPhase(eq("release"), eq("placement"), eq("failure"), elapsedPhaseMillis());
    inOrder.verify(sleeper).sleep(Duration.ofSeconds(5));
    inOrder
        .verify(metrics)
        .recordSlotPhase(eq("release"), eq("placement"), eq("success"), elapsedPhaseMillis());
    verify(metrics, times(2))
        .recordSlotPhase(eq("release"), eq("placement"), anyString(), elapsedPhaseMillis());
    assertThat(slotStore.findById(slotId)).as("row deleted after healed retry").isEmpty();
  }

  private String seedSlot(String slotId, SlotStatus status, String owner, SlotStatus prevStatus) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(CATEGORY);
    slot.setResourceName("idx-" + slotId);
    slot.setSpec(new EngineTestSlotSpec("idx-" + slotId, null));
    slot.setStatus(status);
    slot.setPrevStatus(prevStatus);
    slot.setOwner(owner);
    slot.setCreatedAt(Instant.now());
    slot.setStateChangedAt(Instant.now());
    slot.setExpiresAt(Instant.now().plusSeconds(3600));
    slotStore.save(slot);
    return slotId;
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }
}
