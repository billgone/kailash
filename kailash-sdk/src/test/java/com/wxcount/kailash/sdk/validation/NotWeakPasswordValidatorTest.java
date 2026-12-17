/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.validation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotWeakPasswordValidatorTest {

  private final NotWeakPasswordValidator validator = new NotWeakPasswordValidator();

  @Test
  void blacklist_holdsCanonicalTop100Entries() {

    assertTrue(WeakPasswordBlacklist.isWeak("123456"), "first entry 123456 must be present");
    assertTrue(WeakPasswordBlacklist.isWeak("hunter"), "middle entry hunter must be present");
    assertTrue(WeakPasswordBlacklist.isWeak("taylor"), "last entry taylor must be present");
    assertTrue(WeakPasswordBlacklist.isWeak("password"), "password must be in the top-100");
    assertTrue(WeakPasswordBlacklist.isWeak("12345678"), "12345678 must be in the top-100");
    assertTrue(WeakPasswordBlacklist.isWeak("qwertyuiop"), "qwertyuiop must be in the top-100");
    assertTrue(WeakPasswordBlacklist.isWeak("trustno1"), "trustno1 must be in the top-100");
  }

  @Test
  void isWeak_caseInsensitive() {

    assertTrue(WeakPasswordBlacklist.isWeak("Password"));
    assertTrue(WeakPasswordBlacklist.isWeak("PASSWORD"));
    assertTrue(WeakPasswordBlacklist.isWeak("TrustNo1"));
  }

  @Test
  void isWeak_strongPasswordsPass() {

    assertFalse(WeakPasswordBlacklist.isWeak("alice-pass123"));
    assertFalse(WeakPasswordBlacklist.isWeak("kailash_dev_root"));
    assertFalse(WeakPasswordBlacklist.isWeak("newpass123"));
  }

  @Test
  void validator_nullPasses_notBlankOwnsNull() {

    assertTrue(validator.isValid(null, null));
  }

  @Test
  void validator_weakRejected_strongAccepted() {
    assertFalse(validator.isValid("password", null));
    assertFalse(validator.isValid("Dragon", null));
    assertTrue(validator.isValid("alice-pass123", null));
  }
}
