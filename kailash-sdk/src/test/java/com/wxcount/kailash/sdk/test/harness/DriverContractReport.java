/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class DriverContractReport {

  public record Failure(String step, String message, Throwable cause) {

    @Override
    public String toString() {
      return "[" + step + "] " + message + (cause == null ? "" : " (" + rootMessage(cause) + ")");
    }

    private static String rootMessage(Throwable throwable) {
      Throwable root = throwable;
      while (root.getCause() != null) {
        root = root.getCause();
      }
      return root.toString();
    }
  }

  private final List<String> steps = new ArrayList<>();
  private final List<Failure> failures = new ArrayList<>();

  void step(String description) {
    steps.add(description);
  }

  void failure(String step, String message, Throwable cause) {
    failures.add(new Failure(step, message, cause));
  }

  public List<String> steps() {
    return Collections.unmodifiableList(steps);
  }

  public List<Failure> failures() {
    return Collections.unmodifiableList(failures);
  }

  @Override
  public String toString() {
    return "DriverContractReport{steps=" + steps + ", failures=" + failures + "}";
  }
}
