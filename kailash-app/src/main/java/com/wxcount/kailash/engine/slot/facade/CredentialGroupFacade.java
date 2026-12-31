/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BaseException;
import com.wxcount.kailash.engine.agent.dispatch.AgentSlotDriverResolver;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.slot.service.CredentialGroupService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class CredentialGroupFacade implements CredentialGroupMembership {

  private static final AuthContext.CurrentUser EMBEDDED_PRINCIPAL =
      new AuthContext.CurrentUser(
          AgentSlotDriverResolver.EMBEDDED_AGENT_ID,
          AgentSlotDriverResolver.EMBEDDED_AGENT_ID,
          UserRole.AGENT,
          null);

  private final CredentialGroupService credentialGroupService;
  private final KailashMetrics metrics;

  public CredentialGroupFacade(
      CredentialGroupService credentialGroupService, KailashMetrics metrics) {
    this.credentialGroupService = credentialGroupService;
    this.metrics = metrics;
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public CredentialGroupJoinResult join(
      long credentialGroupId, String slotId, String requestedPassword) {
    return timedJoin(
        () ->
            credentialGroupService.join(
                EMBEDDED_PRINCIPAL, credentialGroupId, slotId, requestedPassword));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public CredentialGroupJoinResult join(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      String requestedPassword) {
    return timedJoin(
        () -> credentialGroupService.join(principal, credentialGroupId, slotId, requestedPassword));
  }

  private CredentialGroupJoinResult timedJoin(Supplier<CredentialGroupJoinResult> operation) {
    long start = System.currentTimeMillis();
    String outcome = "success";
    try {
      CredentialGroupJoinResult result = operation.get();
      outcome =
          result.decision() == CredentialGroupJoinDecision.IN_PROGRESS ? "in_progress" : "success";
      return result;
    } catch (RuntimeException e) {
      outcome = outcomeOf(e);
      throw e;
    } finally {
      recordAfterCommit("join", outcome, start);
    }
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void confirm(
      long credentialGroupId, String slotId, String actualPassword, String groupHex) {
    timed(
        "confirm",
        () -> {
          credentialGroupService.confirm(
              EMBEDDED_PRINCIPAL, credentialGroupId, slotId, actualPassword, groupHex);
          return null;
        });
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void confirm(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      String actualPassword,
      String groupHex) {
    timed(
        "confirm",
        () -> {
          credentialGroupService.confirm(
              principal, credentialGroupId, slotId, actualPassword, groupHex);
          return null;
        });
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public CredentialGroupLeaveResult leave(
      long credentialGroupId, String slotId, boolean accountCreated) {
    return timed(
        "leave",
        () ->
            credentialGroupService.leave(
                EMBEDDED_PRINCIPAL, credentialGroupId, slotId, accountCreated));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public CredentialGroupLeaveResult leave(
      AuthContext.CurrentUser principal,
      long credentialGroupId,
      String slotId,
      boolean accountCreated) {
    return timed(
        "leave",
        () -> credentialGroupService.leave(principal, credentialGroupId, slotId, accountCreated));
  }

  private <T> T timed(String operationName, Supplier<T> operation) {
    long start = System.currentTimeMillis();
    String outcome = "success";
    try {
      T result = operation.get();
      outcome = "success";
      return result;
    } catch (RuntimeException e) {
      outcome = outcomeOf(e);
      throw e;
    } finally {
      recordAfterCommit(operationName, outcome, start);
    }
  }

  private void recordAfterCommit(String operation, String outcome, long start) {
    String observedOutcome = outcome;
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              String completedOutcome = observedOutcome;
              if (status != STATUS_COMMITTED
                  && ("success".equals(observedOutcome) || "in_progress".equals(observedOutcome))) {
                completedOutcome = "internal_error";
              }
              metrics.recordCredentialGroupOperation(
                  operation, completedOutcome, System.currentTimeMillis() - start);
            }
          });
      return;
    }
    metrics.recordCredentialGroupOperation(
        operation, observedOutcome, System.currentTimeMillis() - start);
  }

  private static String outcomeOf(RuntimeException failure) {
    if (failure instanceof BaseException exception
        && exception.getHttpStatus() >= 400
        && exception.getHttpStatus() < 500) {
      return "business_rejection";
    }
    return "internal_error";
  }
}
