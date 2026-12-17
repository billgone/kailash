/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.api.SnapshotApi;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
public class SnapshotFacade implements SnapshotApi {

  private final SlotService slotService;
  private final SlotFacade slotFacade;
  private final ProviderSnapshotGuard providerSnapshotGuard;
  private final ObjectFactory<SnapshotFacade> self;

  public SnapshotFacade(
      SlotService slotService,
      SlotFacade slotFacade,
      ProviderSnapshotGuard providerSnapshotGuard,
      ObjectFactory<SnapshotFacade> self) {
    this.slotService = slotService;
    this.slotFacade = slotFacade;
    this.providerSnapshotGuard = providerSnapshotGuard;
    this.self = self;
  }

  @Override
  public void restore(String snapshotId) {
    long startMillis = System.currentTimeMillis();
    SlotSnapshotClaim claim = self.getObject().restoreClaimInTransaction(snapshotId);
    SlotEntity slot = claim.slot();
    try {
      slotFacade.withInstanceReadLock(
          slot.getCategory(),
          slot.getInstanceName(),
          () -> slotService.driverRestore(slot, claim.snapshot().getSnapshotRef()));
    } catch (UnsupportedOperationException e) {

      RuntimeException translated =
          SlotFacade.templateDistributionUnsupported(slot.getCategory(), e);
      self.getObject()
          .restoreRevertInTransaction(slot.getSlotId(), snapshotId, translated, startMillis);
      throw translated;
    } catch (RuntimeException e) {

      self.getObject().restoreRevertInTransaction(slot.getSlotId(), snapshotId, e, startMillis);
      throw e;
    }
    self.getObject().restoreFinalizeInTransaction(slot.getSlotId(), snapshotId, startMillis);
  }

  @Transactional
  public SlotSnapshotClaim restoreClaimInTransaction(String snapshotId) {
    SnapshotEntity snap = slotService.findSnapshotOrThrow(snapshotId);
    Authz.checkSnapshotOwner(snap, AuthContext.get());
    providerSnapshotGuard.requireUsableByTenant(
        snap.getAgentId(), Authz.tenantOf(AuthContext.get()));
    SlotEntity slot = slotService.lockSlotOrThrow(snap.getSlotId());
    checkSnapshotOwnershipAffinity(snap, slot);
    slotService.claimRestoring(slot);
    return new SlotSnapshotClaim(slot, snap);
  }

  private void checkSnapshotOwnershipAffinity(SnapshotEntity snap, SlotEntity slot) {
    String slotAgentId = slotService.agentIdOf(slot);
    if (Objects.equals(snap.getAgentId(), slotAgentId)) {
      return;
    }
    throw new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "snapshot "
            + snap.getSnapshotId()
            + " belongs to "
            + describeOwnership(snap.getAgentId())
            + " but slot "
            + slot.getSlotId()
            + " sits on "
            + describeOwnership(slotAgentId)
            + " - snapshot and slot must share the same agent ownership (BYOC spec 8.1)");
  }

  private static String describeOwnership(String agentId) {
    return agentId == null ? "the control plane (LOCAL)" : "agent " + agentId;
  }

  @Transactional
  public void restoreFinalizeInTransaction(String slotId, String snapshotId, long startMillis) {
    slotService.finalizeRestore(slotId, snapshotId, startMillis);
  }

  @Transactional
  public void restoreRevertInTransaction(
      String slotId, String snapshotId, RuntimeException cause, long startMillis) {
    slotService.revertRestore(slotId, snapshotId, cause, startMillis);
  }

  @Override
  public void deleteSnapshot(String snapshotId) {
    self.getObject().deleteInTransaction(snapshotId);
  }

  @Transactional
  public void deleteInTransaction(String snapshotId) {
    SnapshotEntity snap = slotService.findSnapshotOrThrow(snapshotId);
    Authz.checkSnapshotOwner(snap, AuthContext.get());
    slotService.deleteSnapshot(snap, false, TriggerSource.API);
  }
}
