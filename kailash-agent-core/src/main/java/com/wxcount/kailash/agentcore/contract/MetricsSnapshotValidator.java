/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class MetricsSnapshotValidator {

  static final int MAX_FAMILY_NAME_LENGTH = 256;

  static final int MAX_HELP_LENGTH = 1024;

  static final int MAX_LABEL_NAME_LENGTH = 128;

  static final int MAX_LABEL_VALUE_BYTES = 4096;

  static final int MAX_LABELS_PER_POINT = 32;

  static final Pattern FAMILY_NAME_PATTERN = Pattern.compile("[a-zA-Z_:][a-zA-Z0-9_:]*");

  static final Pattern LABEL_NAME_PATTERN = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");

  private static final String[] RESERVED_SUFFIXES = {"_total", "_created", "_bucket", "_info"};

  private MetricsSnapshotValidator() {}

  public static void validate(MetricsSnapshot snapshot, MetricsSnapshotLimits limits) {
    if (snapshot.schemaVersion() != MetricsSnapshotJson.SCHEMA_VERSION) {
      throw badArgument(
          "unsupported schemaVersion "
              + snapshot.schemaVersion()
              + " (this engine only implements "
              + MetricsSnapshotJson.SCHEMA_VERSION
              + ")");
    }
    if (snapshot.families().size() > limits.maxFamilies()) {
      throw badArgument(
          "too many metric families: "
              + snapshot.families().size()
              + " exceeds the configured limit of "
              + limits.maxFamilies());
    }
    Set<String> familyNames = new HashSet<>();
    int totalPoints = 0;
    for (MetricFamily family : snapshot.families()) {
      checkFamilyName(family.name());
      if (family.help() != null && family.help().length() > MAX_HELP_LENGTH) {
        throw badArgument(
            "help text must be at most "
                + MAX_HELP_LENGTH
                + " characters, family "
                + family.name());
      }
      if (!familyNames.add(family.name())) {
        throw badArgument("duplicate metric family name: " + family.name());
      }
      totalPoints += family.points().size();
      if (totalPoints > limits.maxPoints()) {
        throw badArgument(
            "too many data points: more than "
                + totalPoints
                + " would exceed the configured limit of "
                + limits.maxPoints()
                + " data points");
      }
      checkPoints(family);
    }
  }

  private static void checkFamilyName(String name) {
    if (name == null || name.isBlank()) {
      throw badArgument("metric family name must not be blank");
    }
    if (name.length() > MAX_FAMILY_NAME_LENGTH) {
      throw badArgument(
          "metric family name must be at most " + MAX_FAMILY_NAME_LENGTH + " characters: " + name);
    }
    for (String suffix : RESERVED_SUFFIXES) {
      if (name.endsWith(suffix)) {
        throw badArgument(
            "metric family name must not end with "
                + suffix
                + " (reserved for exposition): "
                + name);
      }
    }
    if (!FAMILY_NAME_PATTERN.matcher(name).matches()) {
      throw badArgument(
          "metric family name must match " + FAMILY_NAME_PATTERN.pattern() + ": " + name);
    }
  }

  private static void checkPoints(MetricFamily family) {
    Set<Map<String, String>> labelSets = new HashSet<>();
    for (DataPoint point : family.points()) {
      checkLabels(family.name(), point.labels());
      if (!labelSets.add(point.labels())) {
        throw badArgument(
            "two data points of family "
                + family.name()
                + " carry identical labels; label sets must be unique within a family");
      }
      if (family.type() == MetricType.COUNTER || family.type() == MetricType.GAUGE) {
        if (point.value() == null) {
          throw badArgument(
              family.type().wireName() + " data point must carry a value, family " + family.name());
        }
      } else if (family.type() != MetricType.INFO) {

        if (point.count() == null || point.sum() == null) {
          throw badArgument(
              family.type().wireName()
                  + " data point must carry count and sum, family "
                  + family.name());
        }
        if (point.count() < 0) {
          throw badArgument(
              "count must be non-negative, family " + family.name() + ": " + point.count());
        }
      }
      checkBuckets(family.name(), point);
      checkQuantiles(family.name(), point.quantiles());
    }
  }

  private static void checkLabels(String familyName, Map<String, String> labels) {
    if (labels.size() > MAX_LABELS_PER_POINT) {
      throw badArgument(
          "a data point must carry at most "
              + MAX_LABELS_PER_POINT
              + " labels, family "
              + familyName
              + ": "
              + labels.size());
    }
    for (Map.Entry<String, String> label : labels.entrySet()) {
      String name = label.getKey();
      if (name.startsWith("__")) {
        throw badArgument(
            "label name must not start with __ (reserved), family " + familyName + ": " + name);
      }
      if ("le".equals(name) || "quantile".equals(name)) {
        throw badArgument(
            "label name must not be 'le' or 'quantile' (reserved), family "
                + familyName
                + ": "
                + name);
      }
      if (name.length() > MAX_LABEL_NAME_LENGTH) {
        throw badArgument(
            "label name must be at most "
                + MAX_LABEL_NAME_LENGTH
                + " characters, family "
                + familyName
                + ": "
                + name);
      }
      if (!LABEL_NAME_PATTERN.matcher(name).matches()) {
        throw badArgument(
            "label name must match "
                + LABEL_NAME_PATTERN.pattern()
                + ", family "
                + familyName
                + ": "
                + name);
      }
      if (label.getValue().getBytes(StandardCharsets.UTF_8).length > MAX_LABEL_VALUE_BYTES) {
        throw badArgument(
            "label value must be at most "
                + MAX_LABEL_VALUE_BYTES
                + " UTF-8 bytes, family "
                + familyName
                + ", label "
                + name);
      }
    }
  }

  private static void checkBuckets(String familyName, DataPoint point) {
    if (point.buckets().isEmpty()) {
      return;
    }
    double previousBound = Double.NEGATIVE_INFINITY;
    long previousCumulative = 0;
    for (Bucket bucket : point.buckets()) {
      if (!Double.isFinite(bucket.upperBound())) {
        throw badArgument(
            "bucket upper bound must be a finite number (the +Inf bucket is implicit), family "
                + familyName);
      }
      if (bucket.upperBound() <= previousBound) {
        throw badArgument("bucket upper bounds must be strictly ascending, family " + familyName);
      }
      if (bucket.cumulativeCount() < 0) {
        throw badArgument("bucket cumulative counts must be non-negative, family " + familyName);
      }
      if (bucket.cumulativeCount() < previousCumulative) {
        throw badArgument("bucket cumulative counts must not decrease, family " + familyName);
      }
      previousBound = bucket.upperBound();
      previousCumulative = bucket.cumulativeCount();
    }
    if (point.count() != null && previousCumulative > point.count()) {
      throw badArgument(
          "the last bucket cumulative count must not exceed the point count, family "
              + familyName
              + ": last cumulative "
              + previousCumulative
              + " > count "
              + point.count());
    }
  }

  private static void checkQuantiles(String familyName, List<Quantile> quantiles) {
    double previousPhi = 0.0;
    for (Quantile quantile : quantiles) {

      if (!Double.isFinite(quantile.phi()) || quantile.phi() <= 0.0 || quantile.phi() > 1.0) {
        throw badArgument(
            "quantile phi must be in (0, 1], family " + familyName + ": " + quantile.phi());
      }
      if (quantile.phi() <= previousPhi) {
        throw badArgument("quantile phis must be strictly ascending, family " + familyName);
      }
      previousPhi = quantile.phi();
    }
  }

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
