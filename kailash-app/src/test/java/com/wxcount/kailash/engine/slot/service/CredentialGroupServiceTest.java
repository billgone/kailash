/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository.GroupLocation;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupState;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CredentialGroupServiceTest {

  private static final long GROUP_ID = 41L;
  private static final String SLOT_ID = "slot-a";
  private static final String PASSWORD = "Correct-Horse-9!";
  private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
  private static final AuthContext.CurrentUser OWNER =
      new AuthContext.CurrentUser("agent-a", "agent-a", UserRole.AGENT, null);
  private static final AuthContext.CurrentUser EMBEDDED =
      new AuthContext.CurrentUser("embedded", "agent-embedded", UserRole.AGENT, null);

  private CredentialGroupRepository groupRepository;
  private SlotRepository slotRepository;
  private InstanceRepository instanceRepository;
  private SpecModuleRegistry specModules;
  private CredentialGroupService service;
  private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);
  private GroupLocation located;
  private CredentialGroupEntity latestGroup;
  private SlotEntity slot;
  private InstanceEntity instance;

  @BeforeEach
  void setUp() {
    groupRepository = mock(CredentialGroupRepository.class);
    slotRepository = mock(SlotRepository.class);
    instanceRepository = mock(InstanceRepository.class);
    specModules = mock(SpecModuleRegistry.class);
    Clock clock = mock(Clock.class);
    when(clock.instant()).thenAnswer(invocation -> currentTime.get());
    service =
        new CredentialGroupService(
            groupRepository, slotRepository, instanceRepository, specModules, clock);
    located = mock(GroupLocation.class);
    when(located.getCategory()).thenReturn("postgresql");
    when(located.getInstanceName()).thenReturn("pg-1");
    latestGroup = group(CredentialGroupState.PENDING);
    slot = slot(SLOT_ID, GROUP_ID, SlotStatus.ALLOCATING);
    instance = new InstanceEntity();
    instance.setAgentId("agent-a");
    when(groupRepository.findLocationById(GROUP_ID)).thenReturn(Optional.of(located));
    when(groupRepository.findByIdForUpdate(GROUP_ID)).thenReturn(Optional.of(latestGroup));
    when(slotRepository.findBySlotIdForUpdate(SLOT_ID)).thenReturn(Optional.of(slot));
    when(instanceRepository.findByCategoryAndNameForUpdate("postgresql", "pg-1"))
        .thenReturn(Optional.of(instance));
    when(specModules.byCategory("postgresql")).thenReturn(Optional.empty());
    when(slotRepository.findByCredentialGroupIdAndStatusOrderByCreatedAtAscSlotIdAsc(
            GROUP_ID, SlotStatus.ALLOCATING))
        .thenReturn(List.of(slot));
  }

  @Test
  @DisplayName("join：首次定位不到组行按状态损坏报错，不能靠 slot 反查组")
  void join_missingGroupFailsWithoutMemberQueries() {
    when(groupRepository.findLocationById(GROUP_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("credential group");

    verify(groupRepository, never()).findByIdForUpdate(anyLong());
    verifyNoMoreInteractions(slotRepository, instanceRepository);
  }

  @Test
  @DisplayName("join：定位阶段不加载组实体，最终锁读基于最新组行")
  void join_locationLookupDoesNotLoadGroupEntity() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);

    var result = service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD);

    assertThat(result.decision()).isEqualTo(CredentialGroupJoinDecision.REUSE);
    verify(groupRepository, never()).findById(anyLong());
    verify(groupRepository).findLocationById(GROUP_ID);
    verify(groupRepository).findByIdForUpdate(GROUP_ID);
  }

  @Test
  @DisplayName("join：接任 CREATE 同步覆盖 PENDING 占位密码，供 slot 删除后的补偿使用")
  void join_pendingCreateUpdatesPlaceholderPassword() {
    latestGroup.setPassword("former-creator-password");
    stubAllocating(slot);

    assertThat(service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.CREATE);

    assertThat(latestGroup.getPassword()).isEqualTo(PASSWORD);
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
  }

  @Test
  @DisplayName("join：PENDING 他人申请密码一致返回 IN_PROGRESS，不一致返回 400")
  void join_pendingOtherMemberComparesCreatorPassword() {
    SlotEntity creator = slot("slot-0", GROUP_ID, SlotStatus.ALLOCATING);
    creator.setCreatedAt(NOW.minusSeconds(10));
    stubAllocating(creator, slot);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(creator, slot));

    var waiting = service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD);
    assertThat(waiting.decision()).isEqualTo(CredentialGroupJoinDecision.IN_PROGRESS);
    assertThat(waiting.password()).isNull();
    assertThat(waiting.memberResourceNames()).isEmpty();

    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, "Wrong-Password-9!"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("password does not match");
  }

  @Test
  @DisplayName("join：PENDING 并列创建时刻由 slotId 决定创建者")
  void join_pendingTieUsesSlotId() {
    SlotEntity other = slot("slot-b", GROUP_ID, SlotStatus.ALLOCATING);
    stubAllocating(slot, other);

    assertThat(service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.CREATE);
  }

  @Test
  @DisplayName("join：ACTIVE 密码一致返回 REUSE，附组密码、hex 和已交付成员资源名")
  void join_activeMatchingPasswordReuses() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    latestGroup.setGroupHex("a1b2c3d4");
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(true);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));
    SlotEntity ready = slot("slot-ready", GROUP_ID, SlotStatus.PROVISIONED);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(slot, ready));

    var result = service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD);

    assertThat(result.decision()).isEqualTo(CredentialGroupJoinDecision.REUSE);
    assertThat(result.password()).isEqualTo(PASSWORD);
    assertThat(result.groupHex()).isEqualTo("a1b2c3d4");
    assertThat(result.memberResourceNames()).containsExactly("resource-slot-ready");
  }

  @Test
  @DisplayName("join：ACTIVE 密码不一致累计失败，第五次后即使密码正确也拒绝")
  void join_activeFailuresLockForFiveMinutes() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);

    for (int i = 0; i < 4; i++) {
      String wrongPassword = "wrong-" + i;
      assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, wrongPassword))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("password does not match");
    }
    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, "wrong-4"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("failure limit");
  }

  @Test
  @DisplayName("join：同一 service 实例推进 301 秒后解除失败窗口锁定")
  void join_failureWindowExpiresOnSameServiceInstance() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, "wrong"))
          .isInstanceOf(BadRequestException.class);
    }
    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("failure limit");
    currentTime.set(NOW.plusSeconds(301));

    assertThat(service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.REUSE);
  }

  @Test
  @DisplayName("join：弱密码在任何状态判断前拒绝")
  void join_weakPasswordRejected() {
    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, "password"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("too common");
  }

  @Test
  @DisplayName("join：并发错误密码最多记五次，其余请求直接落在锁定分支")
  void join_concurrentFailuresAreAtomic() throws Exception {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    var executor = Executors.newFixedThreadPool(12);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger mismatches = new AtomicInteger();
    AtomicInteger locked = new AtomicInteger();
    try {
      var futures =
          java.util.stream.IntStream.range(0, 24)
              .mapToObj(
                  i ->
                      executor.submit(
                          () -> {
                            start.await();
                            try {
                              service.join(OWNER, GROUP_ID, SLOT_ID, "wrong");
                              return "unexpected";
                            } catch (BadRequestException e) {
                              return e.getMessage().contains("limit") ? "locked" : "mismatch";
                            }
                          }))
              .toList();
      start.countDown();
      for (var future : futures) {
        String outcome = future.get(5, TimeUnit.SECONDS);
        if (outcome.equals("locked")) {
          locked.incrementAndGet();
        } else if (outcome.equals("mismatch")) {
          mismatches.incrementAndGet();
        } else {
          throw new AssertionError("错误密码竟被接受: " + outcome);
        }
      }
    } finally {
      executor.shutdownNow();
    }
    assertThat(mismatches).hasValue(5);
    assertThat(locked).hasValue(19);
  }

  @Test
  @DisplayName("join：RELEASING 返回 IN_PROGRESS，不复活组")
  void join_releasingReturnsInProgress() {
    latestGroup.setState(CredentialGroupState.RELEASING);

    var result = service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD);

    assertThat(result.decision()).isEqualTo(CredentialGroupJoinDecision.IN_PROGRESS);
    assertThat(result.memberResourceNames()).isEmpty();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
  }

  @Test
  @DisplayName("join：join 与 confirm 成员行缺失即报状态损坏")
  void joinAndConfirm_missingMemberFails() {
    when(slotRepository.findBySlotIdForUpdate(SLOT_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, null))
        .isInstanceOf(InternalErrorException.class);
  }

  @ParameterizedTest
  @EnumSource(
      value = SlotStatus.class,
      names = {"ALLOCATING", "PROVISIONED", "FAILED"})
  @DisplayName("join/confirm/leave：成员行存在但组 id 不一致，三个入口都拒绝")
  void memberGroupMismatchRejectedForEveryOperation(SlotStatus status) {
    slot.setStatus(status);
    slot.setCredentialGroupId(999L);

    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, null))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> service.leave(OWNER, GROUP_ID, SLOT_ID, true))
        .isInstanceOf(InternalErrorException.class);
    verify(groupRepository, never()).findByIdForUpdate(anyLong());
  }

  @Test
  @DisplayName("confirm：PENDING 写 ACTIVE 并覆盖密码，仅 ES/MinIO 写 hex")
  void confirm_pendingActivatesAndOverwritesPassword() {
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(true);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));
    latestGroup.setPassword("stale-placeholder");
    latestGroup.setGroupHex("stale-hex");

    service.confirm(OWNER, GROUP_ID, SLOT_ID, "Actual-Password-8!", "0123abcd");

    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.ACTIVE);
    assertThat(latestGroup.getPassword()).isEqualTo("Actual-Password-8!");
    assertThat(latestGroup.getGroupHex()).isEqualTo("0123abcd");
  }

  @Test
  @DisplayName("confirm：非 ES/MinIO 类别忽略上报 hex 并保持组行 hex 为空")
  void confirm_nonHexCategoryClearsHex() {
    latestGroup.setGroupHex("stale");
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(false);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));

    service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, "ignored-hex");

    assertThat(latestGroup.getGroupHex()).isNull();
  }

  @Test
  @DisplayName("confirm：ACTIVE 相同密码与 hex 幂等，任一不一致按状态损坏报错")
  void confirm_activeRequiresExactIdempotency() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    latestGroup.setGroupHex("a1b2c3d4");
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(true);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));

    service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, "a1b2c3d4");
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, "different", "a1b2c3d4"))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, "different"))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName("confirm：ES/MinIO 缺 hex、RELEASING 重复确认均报错，不回退状态")
  void confirm_rejectsMissingHexAndReleasing() {
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(true);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, null))
        .isInstanceOf(InternalErrorException.class);

    latestGroup.setState(CredentialGroupState.RELEASING);
    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, "a1b2c3d4"))
        .isInstanceOf(ConflictException.class);
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
  }

  @Test
  @DisplayName("leave：PENDING 创建者 accountCreated=true 推 ACTIVE 并写实际密码")
  void leave_pendingCreatedAccountActivatesGroup() {
    latestGroup.setState(CredentialGroupState.PENDING);
    latestGroup.setPassword("placeholder");

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
    assertThat(latestGroup.getPassword()).isEqualTo(PASSWORD);
    assertThat(slot.getCredentialGroupLeftAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("leave：PENDING 非创建者不能凭 accountCreated=true 激活并覆盖组密码")
  void leave_pendingRejectsNonCreatorClaimingAccountCreated() {
    SlotEntity creator = slot("slot-0", GROUP_ID, SlotStatus.ALLOCATING);
    creator.setCreatedAt(NOW.minusSeconds(10));
    stubAllocating(creator, slot);

    assertThatThrownBy(() -> service.leave(OWNER, GROUP_ID, SLOT_ID, true))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("creator");
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
    assertThat(latestGroup.getPassword()).isEqualTo("placeholder");
    assertThat(slot.getCredentialGroupLeftAt()).isNull();
  }

  @Test
  @DisplayName("leave：PENDING 未建账号且仍有 ALLOCATING 成员，保持 PENDING 并允许接任")
  void leave_pendingWithoutAccountKeepsGroupPending() {
    SlotEntity next = slot("slot-next", GROUP_ID, SlotStatus.ALLOCATING);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(next));

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, false);

    assertThat(result.last()).isFalse();
    assertThat(result.memberResourceNames()).isEmpty();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
    assertThat(latestGroup.getPassword()).isEqualTo("placeholder");
    stubAllocating(next);
    when(slotRepository.findBySlotIdForUpdate("slot-next")).thenReturn(Optional.of(next));
    assertThat(service.join(OWNER, GROUP_ID, "slot-next", PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.CREATE);
  }

  @Test
  @DisplayName("leave：PENDING 无成员时保持 PENDING，由后续删组流程收口")
  void leave_pendingLastWithoutAccountStaysPending() {
    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, false);

    assertThat(result.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
  }

  @Test
  @DisplayName("leave：ACTIVE 还有其他成员则保留 ACTIVE，末位才推 RELEASING")
  void leave_activeTransitionsOnlyOnLastMember() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    SlotEntity other = slot("slot-b", GROUP_ID, SlotStatus.PROVISIONED);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(other));
    assertThat(service.leave(OWNER, GROUP_ID, SLOT_ID, true).last()).isFalse();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.ACTIVE);

    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of());
    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);
    assertThat(result.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
  }

  @Test
  @DisplayName("leave：PENDING 创建者先标记退组，重复 leave 不找创建者、不激活且保持密码与 hex")
  void leave_pendingCreatorRepeatDoesNotActivateOrResolveCreator() {
    latestGroup.setPassword("successor-password");
    latestGroup.setGroupHex("frozen-hex");

    var first = service.leave(OWNER, GROUP_ID, SLOT_ID, false);

    assertThat(first.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
    currentTime.set(NOW.plusSeconds(60));

    var repeated = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(repeated.last()).isTrue();
    assertThat(repeated.memberResourceNames()).isEmpty();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
    assertThat(latestGroup.getPassword()).isEqualTo("successor-password");
    assertThat(latestGroup.getGroupHex()).isEqualTo("frozen-hex");
    assertThat(slot.getCredentialGroupLeftAt()).isEqualTo(NOW);
    verify(slotRepository, never())
        .findByCredentialGroupIdAndStatusOrderByCreatedAtAscSlotIdAsc(
            GROUP_ID, SlotStatus.ALLOCATING);
  }

  @Test
  @DisplayName("leave：ACTIVE 创建者先标记退组，重复 leave 仍按当前成员判末位且不改密码与 hex")
  void leave_activeCreatorRepeatIsIdempotent() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    latestGroup.setGroupHex("frozen-hex");

    assertThat(service.leave(OWNER, GROUP_ID, SLOT_ID, true).last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
    currentTime.set(NOW.plusSeconds(60));

    var repeated = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(repeated.last()).isTrue();
    assertThat(repeated.memberResourceNames()).isEmpty();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
    assertThat(latestGroup.getPassword()).isEqualTo(PASSWORD);
    assertThat(latestGroup.getGroupHex()).isEqualTo("frozen-hex");
    assertThat(slot.getCredentialGroupLeftAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("leave：ALLOCATING 挡末位判断，但不进成员资源名")
  void leave_allocatingBlocksLastButHasNoResourceName() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    SlotEntity allocating = slot("allocating", GROUP_ID, SlotStatus.ALLOCATING);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(allocating));

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isFalse();
    assertThat(result.memberResourceNames()).isEmpty();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.ACTIVE);
  }

  @Test
  @DisplayName("leave：仓储排除 FAILED 后无其他成员即末位")
  void leave_failedRowsDoNotBlockLast() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of());

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isTrue();
    assertThat(result.memberResourceNames()).isEmpty();
    verify(slotRepository)
        .findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED);
  }

  @Test
  @DisplayName("leave：slot 行已删除时按冻结双 id 处理，组存在仍能判末位")
  void leave_missingSlotUsesFrozenIds() {
    when(slotRepository.findBySlotIdForUpdate(SLOT_ID)).thenReturn(Optional.empty());
    latestGroup.setState(CredentialGroupState.ACTIVE);

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
    verify(groupRepository).findByIdForUpdate(GROUP_ID);
  }

  @Test
  @DisplayName("leave：slot 缺失的 PENDING 补偿保留组行当前占位密码并激活")
  void leave_missingSlotPendingUsesStoredPlaceholderPassword() {
    latestGroup.setState(CredentialGroupState.PENDING);
    latestGroup.setPassword("successor-password");
    when(slotRepository.findBySlotIdForUpdate(SLOT_ID)).thenReturn(Optional.empty());

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isTrue();
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.RELEASING);
    assertThat(latestGroup.getPassword()).isEqualTo("successor-password");
  }

  @Test
  @DisplayName("leave：定位读和最终锁读组行都不存在时返回 404")
  void leave_missingGroupReturnsNotFound() {
    when(groupRepository.findLocationById(GROUP_ID)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.leave(OWNER, GROUP_ID, SLOT_ID, true))
        .isInstanceOf(NotFoundException.class);

    when(groupRepository.findLocationById(GROUP_ID)).thenReturn(Optional.of(located));
    when(groupRepository.findByIdForUpdate(GROUP_ID)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.leave(OWNER, GROUP_ID, SLOT_ID, true))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  @DisplayName("leave：重复调用保留首次退组时刻，不改变成员关系")
  void leave_isIdempotent() {
    latestGroup.setState(CredentialGroupState.RELEASING);
    Instant firstLeave = NOW.minusSeconds(60);
    slot.setCredentialGroupLeftAt(firstLeave);

    var result = service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    assertThat(result.last()).isTrue();
    assertThat(slot.getCredentialGroupLeftAt()).isEqualTo(firstLeave);
  }

  @ParameterizedTest
  @EnumSource(
      value = CredentialGroupState.class,
      names = {"PENDING", "ACTIVE", "RELEASING"})
  @DisplayName("三个入口：join 按最终锁读状态决策，非归属 agent 一律 403")
  void latestGroupStateAndOwnershipAreAuthoritative(CredentialGroupState latestState) {
    latestGroup.setState(latestState);
    latestGroup.setPassword(PASSWORD);
    CredentialGroupJoinDecision expected =
        switch (latestState) {
          case PENDING -> CredentialGroupJoinDecision.CREATE;
          case ACTIVE -> CredentialGroupJoinDecision.REUSE;
          case RELEASING -> CredentialGroupJoinDecision.IN_PROGRESS;
        };
    assertThat(service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD).decision()).isEqualTo(expected);

    assertThatThrownBy(
            () ->
                service.join(
                    new AuthContext.CurrentUser("x", "other", UserRole.AGENT, null),
                    GROUP_ID,
                    SLOT_ID,
                    PASSWORD))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(
            () ->
                service.confirm(
                    new AuthContext.CurrentUser("x", "other", UserRole.AGENT, null),
                    GROUP_ID,
                    SLOT_ID,
                    PASSWORD,
                    null))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(
            () ->
                service.leave(
                    new AuthContext.CurrentUser("x", "other", UserRole.AGENT, null),
                    GROUP_ID,
                    SLOT_ID,
                    true))
        .isInstanceOf(ForbiddenException.class);
  }

  @Test
  @DisplayName("三个入口：内嵌身份放行，实例重注册后按最新实例归属放行新 agent")
  void embeddedAndReregisteredAgentAuthorized() {
    instance.setAgentId("new-agent");
    stubAllocating(slot);
    AuthContext.CurrentUser newOwner =
        new AuthContext.CurrentUser("new", "new-agent", UserRole.AGENT, null);

    assertThat(service.join(EMBEDDED, GROUP_ID, SLOT_ID, PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.CREATE);
    service.confirm(EMBEDDED, GROUP_ID, SLOT_ID, PASSWORD, null);
    service.leave(EMBEDDED, GROUP_ID, SLOT_ID, true);
    latestGroup.setState(CredentialGroupState.PENDING);
    slot.setCredentialGroupLeftAt(null);
    assertThat(service.join(newOwner, GROUP_ID, SLOT_ID, PASSWORD).decision())
        .isEqualTo(CredentialGroupJoinDecision.CREATE);
  }

  @Test
  @DisplayName("锁序：join/confirm/leave 都是普通定位 → slot → instance → group")
  void lockOrderIsSlotThenInstanceThenGroup() {
    stubAllocating(slot);
    service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD);
    service.confirm(OWNER, GROUP_ID, SLOT_ID, PASSWORD, null);
    service.leave(OWNER, GROUP_ID, SLOT_ID, true);
    when(slotRepository.findBySlotIdForUpdate(SLOT_ID)).thenReturn(Optional.empty());
    service.leave(OWNER, GROUP_ID, SLOT_ID, true);

    InOrder order = inOrder(groupRepository, slotRepository, instanceRepository);
    for (int i = 0; i < 3; i++) {
      order.verify(groupRepository).findLocationById(GROUP_ID);
      order.verify(slotRepository).findBySlotIdForUpdate(SLOT_ID);
      order.verify(instanceRepository).findByCategoryAndNameForUpdate("postgresql", "pg-1");
      order.verify(groupRepository).findByIdForUpdate(GROUP_ID);
    }
    order.verify(groupRepository).findLocationById(GROUP_ID);
    order.verify(slotRepository).findBySlotIdForUpdate(SLOT_ID);
    order.verify(instanceRepository).findByCategoryAndNameForUpdate("postgresql", "pg-1");
    order.verify(groupRepository).findByIdForUpdate(GROUP_ID);
  }

  @Test
  @DisplayName("join：A 用 pwA 失败退组后，B 用 pwB 接任 CREATE 不再与占位密码比较")
  void join_successorCanCreateWithDifferentPassword() {
    SlotEntity creator = slot(SLOT_ID, GROUP_ID, SlotStatus.ALLOCATING);
    latestGroup.setPassword("pwA");
    stubAllocating(creator);
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of());
    assertThat(service.leave(OWNER, GROUP_ID, SLOT_ID, false).last()).isTrue();
    creator.setCredentialGroupLeftAt(NOW);

    SlotEntity successor = slot("slot-b", GROUP_ID, SlotStatus.ALLOCATING);
    stubAllocating(creator, successor);
    when(slotRepository.findBySlotIdForUpdate("slot-b")).thenReturn(Optional.of(successor));

    var result = service.join(OWNER, GROUP_ID, "slot-b", "pwB");

    assertThat(result.decision()).isEqualTo(CredentialGroupJoinDecision.CREATE);
    assertThat(result.password()).isEqualTo("pwB");
    assertThat(latestGroup.getPassword()).isEqualTo("pwB");
  }

  @Test
  @DisplayName("join：ACTIVE 使用组 hex 的类别缺 hex 时按状态损坏报错")
  void join_activeHexCategoryRequiresPersistedHex() {
    latestGroup.setState(CredentialGroupState.ACTIVE);
    latestGroup.setPassword(PASSWORD);
    SpecModule module = mock(SpecModule.class);
    when(module.usesGroupHex()).thenReturn(true);
    when(specModules.byCategory("postgresql")).thenReturn(Optional.of(module));

    assertThatThrownBy(() -> service.join(OWNER, GROUP_ID, SLOT_ID, PASSWORD))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("group hex");
  }

  @Test
  @DisplayName("join：RELEASING 即使请求弱密码也一律返回 IN_PROGRESS")
  void join_releasingWeakPasswordStillInProgress() {
    latestGroup.setState(CredentialGroupState.RELEASING);

    assertThat(service.join(OWNER, GROUP_ID, SLOT_ID, "password").decision())
        .isEqualTo(CredentialGroupJoinDecision.IN_PROGRESS);
  }

  @Test
  @DisplayName("confirm：PENDING 只有最早 ALLOCATING 创建者能激活并覆盖密码")
  void confirm_pendingRejectsNonCreator() {
    SlotEntity creator = slot("slot-0", GROUP_ID, SlotStatus.ALLOCATING);
    creator.setCreatedAt(NOW.minusSeconds(10));
    stubAllocating(creator, slot);

    assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, "attacker-password", null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("creator");
    assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
    assertThat(latestGroup.getPassword()).isEqualTo("placeholder");
  }

  @Test
  @DisplayName("confirm：actualPassword 为 null 或空白时拒绝，组行保持不变")
  void confirm_requiresActualPassword() {
    for (String password : new String[] {null, "  "}) {
      assertThatThrownBy(() -> service.confirm(OWNER, GROUP_ID, SLOT_ID, password, null))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("required");
      assertThat(latestGroup.getState()).isEqualTo(CredentialGroupState.PENDING);
      assertThat(latestGroup.getPassword()).isEqualTo("placeholder");
    }
  }

  private void stubAllocating(SlotEntity... members) {
    when(slotRepository.findByCredentialGroupIdAndStatusOrderByCreatedAtAscSlotIdAsc(
            GROUP_ID, SlotStatus.ALLOCATING))
        .thenReturn(List.of(members));
    when(slotRepository.findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
            GROUP_ID, SlotStatus.FAILED))
        .thenReturn(List.of(members));
  }

  private CredentialGroupEntity group(CredentialGroupState state) {
    CredentialGroupEntity group =
        new CredentialGroupEntity("postgresql", "pg-1", null, "group-user", "placeholder");
    group.setId(GROUP_ID);
    group.setState(state);
    return group;
  }

  private SlotEntity slot(String slotId, Long groupId, SlotStatus status) {
    SlotEntity member = new SlotEntity();
    member.setSlotId(slotId);
    member.setCredentialGroupId(groupId);
    member.setStatus(status);
    member.setResourceName("resource-" + slotId);
    member.setCreatedAt(NOW);
    SlotSpec spec = mock(SlotSpec.class);
    when(spec.requestedCredentials()).thenReturn(new SlotCredentials("group-user", PASSWORD, null));
    member.setSpec(spec);
    return member;
  }
}
