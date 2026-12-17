/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.util.Optional;

interface InstanceRepositoryCustom {

  Optional<InstanceEntity> findByCategoryAndNameForUpdate(String category, String name);
}
