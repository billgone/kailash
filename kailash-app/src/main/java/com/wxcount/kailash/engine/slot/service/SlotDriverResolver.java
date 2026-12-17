/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.driver.SlotDriver;

public interface SlotDriverResolver {

  SlotDriver resolve(SlotEntity slot);

  default SlotDriver resolve(String category, String instanceName) {
    throw new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "resolver does not support instance-addressed resolve (category " + category + ")");
  }
}
