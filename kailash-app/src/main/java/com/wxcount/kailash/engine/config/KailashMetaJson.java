/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import tools.jackson.databind.ObjectMapper;

public final class KailashMetaJson {

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private static volatile ObjectMapper mapper;

  private KailashMetaJson() {

  }

  @SuppressFBWarnings(
      value = "EI_EXPOSE_STATIC_REP2",
      justification =
          "Jackson 3 ObjectMapper is immutable after build; the holder stores the shared "
              + "read-only mapper (same rationale as JacksonHelper.DEFAULT in wxcount-common)")
  public static void install(ObjectMapper m) {
    mapper = m;
  }

  public static ObjectMapper mapper() {
    ObjectMapper m = mapper;
    if (m == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "KailashMetaJson not installed - engine meta initializer bean missing");
    }
    return m;
  }
}
