/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class DriverCapabilityTest {

  @Test
  void defaultCapabilitiesAreEmpty() {
    assertThat(mock(SlotDriver.class, CALLS_REAL_METHODS).capabilities()).isEmpty();
  }

  @Test
  void interfaceJavadocListsFifthDefaultAndDistinguishesCapabilityMeaning() throws Exception {
    String text = Files.readString(sourcePath());
    assertThat(text).contains("A fifth default", "#capabilities()", "differs from");
    assertThat(text.lines().filter(line -> line.matches("^\\s*default .*\\(.*")).count())
        .isEqualTo(4);
  }

  private static Path sourcePath() {
    Path relative = Path.of("src/main/java/com/wxcount/kailash/sdk/driver/SlotDriver.java");
    for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
      Path candidate = dir.resolve(relative);
      if (Files.exists(candidate)) {
        return candidate;
      }
    }
    throw new AssertionError("cannot locate SlotDriver.java from " + Path.of("").toAbsolutePath());
  }
}
