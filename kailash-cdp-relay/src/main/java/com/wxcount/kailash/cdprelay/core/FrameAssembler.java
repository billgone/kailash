/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import tools.jackson.databind.JsonNode;

final class FrameAssembler {

  private final long maxFrameBytes;

  @SuppressWarnings("PMD.AvoidStringBufferField")
  private final StringBuilder buffer = new StringBuilder();

  private boolean complete;
  private boolean overflow;

  FrameAssembler(long maxFrameBytes) {
    this.maxFrameBytes = maxFrameBytes;
  }

  void feed(CharSequence data, boolean last) {
    if (overflow) {
      return;
    }
    buffer.append(data);
    if (buffer.length() > maxFrameBytes) {
      overflow = true;
      buffer.setLength(0);
      return;
    }
    complete = last;
  }

  boolean isOverflow() {
    return overflow;
  }

  JsonNode complete() {
    if (overflow || !complete) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "frame not ready: complete=" + complete + ", overflow=" + overflow);
    }
    try {
      return Json.MAPPER.readTree(buffer.toString());
    } finally {
      reset();
    }
  }

  private void reset() {
    buffer.setLength(0);
    complete = false;
    overflow = false;
  }
}
