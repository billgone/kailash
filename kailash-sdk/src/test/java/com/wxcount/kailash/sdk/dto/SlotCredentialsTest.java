/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotCredentialsTest {

  @Test
  void userPassGroup_valid() {
    SlotCredentials c = new SlotCredentials("elastic", "s3cret", null);
    assertEquals("elastic", c.username());
    assertEquals("s3cret", c.password());
  }

  @Test
  void tokenGroup_valid() {
    SlotCredentials c = new SlotCredentials(null, null, "eyJabc");
    assertEquals("eyJabc", c.token());
  }

  @Test
  void bothGroupsEmpty_rejected() {
    assertThrows(BadRequestException.class, () -> new SlotCredentials(null, null, null));
  }

  @Test
  void bothGroupsFull_rejected() {
    assertThrows(BadRequestException.class, () -> new SlotCredentials("u", "p", "t"));
  }

  @Test
  void usernameWithoutPassword_rejected() {
    assertThrows(BadRequestException.class, () -> new SlotCredentials("u", null, null));
  }

  @Test
  void passwordWithoutUsername_rejected() {
    assertThrows(BadRequestException.class, () -> new SlotCredentials(null, "p", null));
  }

  @Test
  void toString_masksBothCredentialGroups() {
    assertEquals(
        "SlotCredentials(username=***, password=***, token=null)",
        new SlotCredentials("elastic", "s3cret", null).toString());
    assertEquals(
        "SlotCredentials(username=null, password=null, token=***)",
        new SlotCredentials(null, null, "eyJabc").toString());
  }

  @Test
  void emptyUserPassGroup_remainsValidAndRendersNull() {
    SlotCredentials c = new SlotCredentials("", "", null);
    assertEquals("SlotCredentials(username=null, password=null, token=null)", c.toString());
  }

  @Test
  void emptyTokenGroup_remainsValidAndRendersNull() {
    SlotCredentials c = new SlotCredentials(null, null, "");
    assertEquals("SlotCredentials(username=null, password=null, token=null)", c.toString());
  }

  @Test
  void emptyStrings_doNotBypassExactlyOneGroupValidation() {
    assertThrows(BadRequestException.class, () -> new SlotCredentials("", "", ""));
  }

  @Test
  void toString_maskedNoPlaintext() {
    String s = new SlotCredentials("elastic", "s3cret", null).toString();
    assertTrue(
        !s.contains("s3cret") && !s.contains("elastic"),
        "toString must not contain plaintext credentials: " + s);
  }
}
