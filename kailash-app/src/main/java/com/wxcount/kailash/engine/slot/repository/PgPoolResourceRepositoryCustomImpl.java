/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

class PgPoolResourceRepositoryCustomImpl implements PgPoolResourceRepositoryCustom {

  @PersistenceContext private EntityManager entityManager;

  @Override
  public Optional<PgPoolResourceEntity> findByIdForUpdate(String id) {
    return entityManager
        .createQuery(
            "select r from PgPoolResourceEntity r where r.id = :id", PgPoolResourceEntity.class)
        .setParameter("id", id)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultList()
        .stream()
        .findFirst()
        .map(
            entity -> {
              entityManager.refresh(entity);
              return entity;
            });
  }

  @Override
  public List<PgPoolResourceEntity> lockByInstanceAndStateForUpdate(
      String instanceName, PgPoolResourceState state) {
    return entityManager
        .createQuery(
            "select r from PgPoolResourceEntity r where r.instanceName = :instanceName"
                + " and r.state = :state order by r.id",
            PgPoolResourceEntity.class)
        .setParameter("instanceName", instanceName)
        .setParameter("state", state)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultList();
  }

  @Override
  public List<PgPoolResourceEntity> lockExpiredDiscardTombstonesForUpdate(Instant cutoff) {
    return entityManager
        .createQuery(
            "select r from PgPoolResourceEntity r where r.state = 'DISCARDING'"
                + " and r.cleanupConfirmedAt is not null and r.cleanupConfirmedAt <= :cutoff"
                + " order by r.id",
            PgPoolResourceEntity.class)
        .setParameter("cutoff", cutoff)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultList();
  }

  @Override
  public Optional<PgPoolResourceEntity> lockOldestReadyByInstanceNameForUpdate(
      String instanceName) {
    return entityManager
        .createQuery(
            "select r from PgPoolResourceEntity r where r.instanceName = :instanceName"
                + " and r.state = 'READY' order by case when r.lastUsedAt is null then 0 else 1 end,"
                + " r.lastUsedAt, r.id",
            PgPoolResourceEntity.class)
        .setParameter("instanceName", instanceName)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .setMaxResults(1)
        .getResultList()
        .stream()
        .findFirst()
        .map(
            entity -> {
              entityManager.refresh(entity);
              return entity;
            });
  }

  @Override
  public List<PgPoolResourceEntity> lockRecyclableByInstanceNameForUpdate(String instanceName) {
    return entityManager
        .createQuery(
            "select r from PgPoolResourceEntity r where r.instanceName = :instanceName"
                + " and r.state in ('READY', 'PREPARING', 'RECYCLING', 'DISABLED') order by r.id",
            PgPoolResourceEntity.class)
        .setParameter("instanceName", instanceName)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultList();
  }
}
