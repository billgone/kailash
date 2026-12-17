/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryEnablementRepository
    extends JpaRepository<CategoryEnablementEntity, Long> {

  Optional<CategoryEnablementEntity> findByCategory(String category);

  default Optional<Boolean> findEnabled(String category) {
    return findByCategory(category).map(CategoryEnablementEntity::isEnabled);
  }

  default void saveOverride(String category, boolean enabled) {
    CategoryEnablementEntity entity =
        findByCategory(category).orElseGet(() -> new CategoryEnablementEntity(category, enabled));
    entity.setEnabled(enabled);
    save(entity);
  }

  default void deleteOverride(String category) {
    findByCategory(category).ifPresent(this::delete);
  }
}
