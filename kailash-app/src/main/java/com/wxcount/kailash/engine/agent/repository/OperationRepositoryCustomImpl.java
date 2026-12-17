/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.Collection;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class OperationRepositoryCustomImpl implements OperationRepositoryCustom {

  @PersistenceContext private EntityManager entityManager;

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public int updateStatus(
      String id, Collection<OperationStatus> expected, OperationStatus next, Instant finishedAt) {
    entityManager.flush();
    int updated =
        entityManager
            .createQuery(
                "update OperationEntity o set o.status = :next, o.finishedAt = :finishedAt"
                    + " where o.id = :id and o.status in :expected")
            .setParameter("next", next)
            .setParameter("finishedAt", finishedAt)
            .setParameter("id", id)
            .setParameter("expected", expected)
            .executeUpdate();
    entityManager.clear();
    return updated;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public int complete(
      String id,
      Collection<OperationStatus> expected,
      OperationStatus status,
      String result,
      Instant finishedAt) {
    entityManager.flush();
    int updated =
        entityManager
            .createQuery(
                "update OperationEntity o set o.status = :status, o.result = :result,"
                    + " o.finishedAt = :finishedAt where o.id = :id and o.status in :expected")
            .setParameter("status", status)
            .setParameter("result", result)
            .setParameter("finishedAt", finishedAt)
            .setParameter("id", id)
            .setParameter("expected", expected)
            .executeUpdate();
    entityManager.clear();
    return updated;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public int recordCancelledResult(String id, String result) {
    entityManager.flush();
    int updated =
        entityManager
            .createQuery(
                "update OperationEntity o set o.result = :result where o.id = :id and o.status ="
                    + " com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus"
                    + ".CANCELLED and o.result is null")
            .setParameter("result", result)
            .setParameter("id", id)
            .executeUpdate();
    entityManager.clear();
    return updated;
  }
}
