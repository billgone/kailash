/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;

public final class SqliteConstraintViolations {

  static final int SQLITE_CONSTRAINT_ERROR_CODE = 19;

  private SqliteConstraintViolations() {}

  public static DataIntegrityViolationException asConstraintViolation(RuntimeException ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException sql && sql.getErrorCode() == SQLITE_CONSTRAINT_ERROR_CODE) {
        return new DataIntegrityViolationException(sql.getMessage(), ex);
      }
    }
    return null;
  }
}
