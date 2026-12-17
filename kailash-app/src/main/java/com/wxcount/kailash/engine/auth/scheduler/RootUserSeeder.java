/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.scheduler;

import com.wxcount.kailash.engine.auth.facade.UserFacade;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class RootUserSeeder implements ApplicationRunner {

  private final UserFacade userFacade;

  public RootUserSeeder(UserFacade userFacade) {
    this.userFacade = userFacade;
  }

  @Override
  public void run(ApplicationArguments args) {
    userFacade.seedRootIfAbsent();
  }
}
