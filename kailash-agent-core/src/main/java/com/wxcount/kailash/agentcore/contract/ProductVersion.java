/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.Objects;

public record ProductVersion(int major, int minor, int patch)
    implements Comparable<ProductVersion> {

  public static final String WIRE_PATTERN =
      "(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})";

  public ProductVersion {
    if (major < 0 || minor < 0 || patch < 0) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "build version segments must be non-negative, got major="
              + major
              + ", minor="
              + minor
              + ", patch="
              + patch
              + "; use zero or positive values");
    }
  }

  public static ProductVersion parse(String text) {
    if (text == null || !text.matches(WIRE_PATTERN)) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "build version '"
              + text
              + "' (field agentVersion) must be major.minor.patch with no leading zeros,"
              + " expected e.g. 0.11.7");
    }
    String[] segments = text.split("\\.");
    return new ProductVersion(
        Integer.parseInt(segments[0]),
        Integer.parseInt(segments[1]),
        Integer.parseInt(segments[2]));
  }

  public boolean isNewerThan(ProductVersion other) {
    return compareTo(other) > 0;
  }

  @Override
  public int compareTo(ProductVersion other) {
    int result = Integer.compare(major, other.major());
    if (result != 0) {
      return result;
    }
    result = Integer.compare(minor, other.minor());
    if (result != 0) {
      return result;
    }
    return Integer.compare(patch, other.patch());
  }

  @Override
  public String toString() {
    return major + "." + minor + "." + patch;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof ProductVersion version
        && major == version.major()
        && minor == version.minor()
        && patch == version.patch();
  }

  @Override
  public int hashCode() {
    return Objects.hash(major, minor, patch);
  }
}
