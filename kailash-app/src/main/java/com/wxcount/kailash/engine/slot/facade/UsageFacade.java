/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.slot.service.UsageService;
import com.wxcount.kailash.sdk.api.UsageApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.UsageSummaryPage;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UsageFacade implements UsageApi {

  private final UsageService usageService;

  public UsageFacade(UsageService usageService) {
    this.usageService = usageService;
  }

  @Override
  @Transactional(readOnly = true)
  public UsageSummaryPage usageSummary(Instant from, Instant to, int page, int size, String owner) {
    return usageService.usageSummary(AuthContext.get(), from, to, page, size, owner);
  }
}
