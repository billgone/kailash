/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Optional;

class InstanceRepositoryCustomImpl implements InstanceRepositoryCustom {

  @PersistenceContext private EntityManager entityManager;

  @Override
  public Optional<InstanceEntity> findByCategoryAndNameForUpdate(String category, String name) {
    List<InstanceEntity> rows =
        entityManager
            .createQuery(
                "select e from InstanceEntity e where e.category = :category and e.name = :name",
                InstanceEntity.class)
            .setParameter("category", category)
            .setParameter("name", name)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getResultList();
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    InstanceEntity entity = rows.get(0);

    entityManager.refresh(entity);
    return Optional.of(entity);
  }
}
