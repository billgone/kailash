/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.sql.SQLException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.JpaSystemException;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteConstraintViolationsTest {

  @Test
  @DisplayName("GenericJDBCException(cause=SQLException errorCode 19) 归一为 DIVE")
  void normalizesSqliteConstraint() {
    SQLException sqlite = new SQLException("UNIQUE constraint failed: ka_slot.owner", null, 19);
    GenericJDBCException wrapped = new GenericJDBCException("could not execute statement", sqlite);
    JpaSystemException springTranslated = new JpaSystemException(wrapped);

    DataIntegrityViolationException normalized =
        SqliteConstraintViolations.asConstraintViolation(springTranslated);
    assertThat(normalized).isNotNull();
    assertThat(normalized.getMessage()).contains("UNIQUE constraint failed");
    assertThat(normalized.getCause()).isSameAs(springTranslated);
  }

  @Test
  @DisplayName("errorCode != 19（如 Data too long 的 1406）返回 null——不得误判为幂等冲突")
  void leavesOtherErrorsAlone() {
    SQLException tooLong = new SQLException("Data too long for column", null, 1406);
    JpaSystemException ex =
        new JpaSystemException(new GenericJDBCException("could not execute statement", tooLong));
    assertThat(SqliteConstraintViolations.asConstraintViolation(ex)).isNull();

    assertThat(SqliteConstraintViolations.asConstraintViolation(new RuntimeException("plain")))
        .isNull();
  }
}
