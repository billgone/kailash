/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricsSnapshotValidatorTest {

  private static final MetricsSnapshotLimits DEFAULT_LIMITS =
      new MetricsSnapshotLimits(2000, 50000);

  private static DataPoint valuePoint(Map<String, String> labels, double value) {
    return new DataPoint(labels, value, null, null, null, null);
  }

  private static DataPoint histogramPoint(
      Map<String, String> labels, long count, double sum, List<Bucket> buckets) {
    return new DataPoint(labels, null, count, sum, buckets, null);
  }

  private static MetricFamily gaugeFamily(String name, DataPoint point) {
    return new MetricFamily(name, MetricType.GAUGE, null, List.of(point));
  }

  private static void assertRejected(
      ThrowableAssert.ThrowingCallable action, String expectedFragment) {
    assertThatThrownBy(action)
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(expectedFragment)
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  private static MetricsSnapshot boundarySnapshot() {
    Map<String, String> maxLabels = new LinkedHashMap<>();
    for (int i = 0; i < 32; i++) {

      maxLabels.put("n".repeat(124) + String.format("%04d", i), "v".repeat(4096));
    }
    String maxName = "a" + "b".repeat(255);
    return new MetricsSnapshot(
        1,
        List.of(
            gaugeFamily(maxName, valuePoint(maxLabels, 1.0)),
            new MetricFamily(
                "request_duration_seconds",
                MetricType.HISTOGRAM,
                "h".repeat(1024),
                List.of(
                    histogramPoint(
                        Map.of("op", "acquire"),
                        Long.MAX_VALUE,
                        4.1,
                        List.of(
                            new Bucket(0.001, 1), new Bucket(Double.MAX_VALUE, Long.MAX_VALUE))))),
            new MetricFamily(
                "jvm_gc_pause_seconds",
                MetricType.SUMMARY,
                null,
                List.of(
                    new DataPoint(
                        Map.of("gc", "G1 Young Generation"),
                        null,
                        2L,
                        0.009,
                        null,
                        List.of(new Quantile(0.5, 0.003), new Quantile(1.0, 0.008)))))));
  }

  @Test
  void legalSnapshotIncludingBoundariesPasses() {
    assertThatCode(() -> MetricsSnapshotValidator.validate(boundarySnapshot(), DEFAULT_LIMITS))
        .doesNotThrowAnyException();
    assertThatCode(
            () ->
                MetricsSnapshotValidator.validate(
                    new MetricsSnapshot(1, List.of()), DEFAULT_LIMITS))
        .as("an empty families array is legal")
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsSchemaVersionOtherThanOne() {
    MetricsSnapshot snapshot = new MetricsSnapshot(2, List.of());
    assertRejected(
        () -> MetricsSnapshotValidator.validate(snapshot, DEFAULT_LIMITS), "schemaVersion");
  }

  @Test
  void rejectsBlankFamilyName() {
    for (String blank : new String[] {"", "   "}) {
      MetricFamily family = gaugeFamily(blank, valuePoint(Map.of(), 1.0));
      assertRejected(
          () ->
              MetricsSnapshotValidator.validate(
                  new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
          "blank");
    }
  }

  @Test
  void rejectsFamilyNameLongerThan256() {
    MetricFamily family = gaugeFamily("a".repeat(257), valuePoint(Map.of(), 1.0));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
        "256");
  }

  @Test
  void rejectsFamilyNameWithIllegalCharacters() {
    for (String bad : new String[] {"1abc", "my-metric", "a b"}) {
      MetricFamily family = gaugeFamily(bad, valuePoint(Map.of(), 1.0));
      assertRejected(
          () ->
              MetricsSnapshotValidator.validate(
                  new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
          "[a-zA-Z_:]");
    }
  }

  @Test
  void rejectsReservedSuffixFamilyNames() {
    for (String suffix : new String[] {"_total", "_created", "_bucket", "_info"}) {
      MetricFamily family = gaugeFamily("my_metric" + suffix, valuePoint(Map.of(), 1.0));
      assertRejected(
          () ->
              MetricsSnapshotValidator.validate(
                  new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
          suffix);
    }
  }

  @Test
  void rejectsDuplicateFamilyNames() {
    MetricFamily first = gaugeFamily("dup", valuePoint(Map.of("a", "1"), 1.0));
    MetricFamily second = gaugeFamily("dup", valuePoint(Map.of("a", "2"), 2.0));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(first, second)), DEFAULT_LIMITS),
        "duplicate metric family name");
  }

  @Test
  void rejectsTwoDataPointsWithIdenticalLabelsInOneFamily() {
    MetricFamily family =
        new MetricFamily(
            "dup",
            MetricType.GAUGE,
            null,
            List.of(valuePoint(Map.of("a", "1"), 1.0), valuePoint(Map.of("a", "1"), 2.0)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
        "identical labels");
  }

  @Test
  void rejectsIllegalLabelNames() {
    Map<String, String> doubleUnderscore = Map.of("__hidden", "v");
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(
                    1, List.of(gaugeFamily("m", valuePoint(doubleUnderscore, 1.0)))),
                DEFAULT_LIMITS),
        "__");

    Map<String, String> le = Map.of("le", "0.5");
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(le, 1.0)))),
                DEFAULT_LIMITS),
        "le");

    Map<String, String> quantile = Map.of("quantile", "0.5");
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(quantile, 1.0)))),
                DEFAULT_LIMITS),
        "quantile");

    Map<String, String> illegalChar = Map.of("has-dash", "v");
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(illegalChar, 1.0)))),
                DEFAULT_LIMITS),
        "[a-zA-Z_]");

    Map<String, String> tooLong = Map.of("n".repeat(129), "v");
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(tooLong, 1.0)))),
                DEFAULT_LIMITS),
        "128");
  }

  @Test
  void rejectsLabelValueLongerThan4096Bytes() {
    Map<String, String> labels = Map.of("env", "v".repeat(4097));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(labels, 1.0)))),
                DEFAULT_LIMITS),
        "4096");
  }

  @Test
  void rejectsMoreThan32LabelsOnOneDataPoint() {
    Map<String, String> labels = new LinkedHashMap<>();
    for (int i = 0; i < 33; i++) {
      labels.put("l" + i, "v");
    }
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeFamily("m", valuePoint(labels, 1.0)))),
                DEFAULT_LIMITS),
        "32");
  }

  @Test
  void rejectsCounterOrGaugeMissingValue() {
    MetricFamily counter =
        new MetricFamily(
            "c",
            MetricType.COUNTER,
            null,
            List.of(new DataPoint(Map.of(), null, null, null, null, null)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(counter)), DEFAULT_LIMITS),
        "value");

    MetricFamily gauge =
        new MetricFamily(
            "g",
            MetricType.GAUGE,
            null,
            List.of(new DataPoint(Map.of(), null, null, null, null, null)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gauge)), DEFAULT_LIMITS),
        "value");
  }

  @Test
  void rejectsDistributionMissingCountOrSum() {
    MetricFamily histogramMissingCount =
        new MetricFamily(
            "h1",
            MetricType.HISTOGRAM,
            null,
            List.of(new DataPoint(Map.of(), null, null, 4.1, List.of(new Bucket(1.0, 5)), null)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(histogramMissingCount)), DEFAULT_LIMITS),
        "count");

    MetricFamily histogramMissingSum =
        new MetricFamily(
            "h2",
            MetricType.HISTOGRAM,
            null,
            List.of(new DataPoint(Map.of(), null, 10L, null, List.of(new Bucket(1.0, 5)), null)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(histogramMissingSum)), DEFAULT_LIMITS),
        "sum");

    MetricFamily gaugeHistogramMissingCount =
        new MetricFamily(
            "h3",
            MetricType.GAUGE_HISTOGRAM,
            null,
            List.of(new DataPoint(Map.of(), null, null, 1.0, null, null)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(gaugeHistogramMissingCount)), DEFAULT_LIMITS),
        "count");

    MetricFamily summaryMissingSum =
        new MetricFamily(
            "s1",
            MetricType.SUMMARY,
            null,
            List.of(
                new DataPoint(Map.of(), null, 2L, null, null, List.of(new Quantile(0.5, 1.0)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(summaryMissingSum)), DEFAULT_LIMITS),
        "sum");
  }

  @Test
  void rejectsNegativeCount() {
    MetricFamily family =
        new MetricFamily(
            "h",
            MetricType.HISTOGRAM,
            null,
            List.of(histogramPoint(Map.of(), -1L, 0.0, List.of())));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
        "non-negative");
  }

  @Test
  void rejectsBucketUpperBoundThatIsNotFiniteOrNotAscending() {
    MetricFamily nonFinite =
        new MetricFamily(
            "h1",
            MetricType.HISTOGRAM,
            null,
            List.of(
                histogramPoint(
                    Map.of(),
                    6L,
                    1.0,
                    List.of(new Bucket(Double.POSITIVE_INFINITY, 5), new Bucket(1.0, 6)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(nonFinite)), DEFAULT_LIMITS),
        "finite");

    MetricFamily descending =
        new MetricFamily(
            "h2",
            MetricType.HISTOGRAM,
            null,
            List.of(
                histogramPoint(
                    Map.of(), 6L, 1.0, List.of(new Bucket(0.005, 1), new Bucket(0.001, 6)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(descending)), DEFAULT_LIMITS),
        "ascending");

    MetricFamily equalBounds =
        new MetricFamily(
            "h3",
            MetricType.HISTOGRAM,
            null,
            List.of(
                histogramPoint(
                    Map.of(), 6L, 1.0, List.of(new Bucket(0.005, 1), new Bucket(0.005, 6)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(equalBounds)), DEFAULT_LIMITS),
        "ascending");
  }

  @Test
  void rejectsNegativeOrDecreasingCumulativeBucketCounts() {
    MetricFamily negative =
        new MetricFamily(
            "h1",
            MetricType.HISTOGRAM,
            null,
            List.of(histogramPoint(Map.of(), 6L, 1.0, List.of(new Bucket(1.0, -1)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(negative)), DEFAULT_LIMITS),
        "non-negative");

    MetricFamily decreasing =
        new MetricFamily(
            "h2",
            MetricType.HISTOGRAM,
            null,
            List.of(
                histogramPoint(
                    Map.of(), 6L, 1.0, List.of(new Bucket(1.0, 5), new Bucket(2.0, 3)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(decreasing)), DEFAULT_LIMITS),
        "decrease");
  }

  @Test
  void rejectsLastCumulativeCountGreaterThanCount() {
    MetricFamily family =
        new MetricFamily(
            "h",
            MetricType.HISTOGRAM,
            null,
            List.of(
                histogramPoint(
                    Map.of(), 10L, 1.0, List.of(new Bucket(1.0, 5), new Bucket(2.0, 11)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
        "count");
  }

  @Test
  void rejectsQuantilePhiOutOfRangeOrNotAscending() {
    MetricFamily zeroPhi =
        new MetricFamily(
            "s1",
            MetricType.SUMMARY,
            null,
            List.of(new DataPoint(Map.of(), null, 2L, 1.0, null, List.of(new Quantile(0.0, 1.0)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(zeroPhi)), DEFAULT_LIMITS),
        "(0, 1]");

    MetricFamily phiAboveOne =
        new MetricFamily(
            "s2",
            MetricType.SUMMARY,
            null,
            List.of(new DataPoint(Map.of(), null, 2L, 1.0, null, List.of(new Quantile(1.5, 1.0)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(phiAboveOne)), DEFAULT_LIMITS),
        "(0, 1]");

    MetricFamily nanPhi =
        new MetricFamily(
            "s2n",
            MetricType.SUMMARY,
            null,
            List.of(
                new DataPoint(
                    Map.of(), null, 2L, 1.0, null, List.of(new Quantile(Double.NaN, 1.0)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(nanPhi)), DEFAULT_LIMITS),
        "(0, 1]");

    MetricFamily descendingPhis =
        new MetricFamily(
            "s3",
            MetricType.SUMMARY,
            null,
            List.of(
                new DataPoint(
                    Map.of(),
                    null,
                    2L,
                    1.0,
                    null,
                    List.of(new Quantile(0.5, 1.0), new Quantile(0.25, 2.0)))));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(descendingPhis)), DEFAULT_LIMITS),
        "ascending");
  }

  @Test
  void rejectsMoreFamiliesThanTheLimit() {
    List<MetricFamily> families = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      families.add(gaugeFamily("fam_" + i, valuePoint(Map.of(), 1.0)));
    }
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, families), new MetricsSnapshotLimits(2, 50000)),
        "families");
  }

  @Test
  void rejectsMoreDataPointsThanTheLimit() {
    List<DataPoint> points = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      points.add(valuePoint(Map.of("i", String.valueOf(i)), 1.0));
    }
    MetricFamily family = new MetricFamily("fam", MetricType.GAUGE, null, points);
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), new MetricsSnapshotLimits(2000, 3)),
        "data points");
  }

  @Test
  void rejectsHelpLongerThan1024Chars() {
    MetricFamily family =
        new MetricFamily(
            "m", MetricType.GAUGE, "h".repeat(1025), List.of(valuePoint(Map.of(), 1.0)));
    assertRejected(
        () ->
            MetricsSnapshotValidator.validate(
                new MetricsSnapshot(1, List.of(family)), DEFAULT_LIMITS),
        "1024");
  }
}
