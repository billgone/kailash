/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.slot.repository.CategoryEnablementRepository;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class CategoryEnablement {

  private final CategoryEnablementRepository repository;

  private final Environment environment;

  public CategoryEnablement(Environment environment, CategoryEnablementRepository repository) {
    this.environment = environment;
    this.repository = repository;
  }

  public boolean isEnabled(String category) {
    return repository
        .findEnabled(category)
        .orElseGet(
            () ->
                environment.getProperty(
                    "kailash.plugin." + category + ".enabled", Boolean.class, false));
  }

  public void setEnabled(String category, Boolean enabled) {
    if (enabled == null) {
      repository.deleteOverride(category);
    } else {
      repository.saveOverride(category, enabled);
    }
  }
}
