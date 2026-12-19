/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricsSnapshotJsonTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static MetricsSnapshot sampleSnapshot() {
    return new MetricsSnapshot(
        1,
        List.of(
            new MetricFamily(
                "executor_completed_tasks",
                MetricType.COUNTER,
                "Completed tasks",
                List.of(
                    new DataPoint(Map.of("name", "taskScheduler"), 37.0, null, null, null, null))),
            new MetricFamily(
                "jvm_memory_used_bytes",
                MetricType.GAUGE,
                "The amount of used memory",
                List.of(
                    new DataPoint(
                        Map.of("area", "heap", "id", "G1 Old Gen"),
                        34866816.0,
                        null,
                        null,
                        null,
                        null))),
            new MetricFamily(
                "request_duration_seconds",
                MetricType.HISTOGRAM,
                null,
                List.of(
                    new DataPoint(
                        Map.of("op", "acquire"),
                        null,
                        1523L,
                        4.1,
                        List.of(
                            new Bucket(0.001, 10), new Bucket(0.005, 40), new Bucket(0.01, 100)),
                        null))),
            new MetricFamily(
                "inflight_duration_seconds",
                MetricType.GAUGE_HISTOGRAM,
                null,
                List.of(
                    new DataPoint(
                        Map.of(),
                        null,
                        5L,
                        1.25,
                        List.of(new Bucket(0.5, 2), new Bucket(2.0, 5)),
                        null))),
            new MetricFamily(
                "jvm_gc_pause_seconds",
                MetricType.SUMMARY,
                "GC pause",
                List.of(
                    new DataPoint(
                        Map.of("gc", "G1 Young Generation"),
                        null,
                        2L,
                        0.009,
                        null,
                        List.of(new Quantile(0.5, 0.003), new Quantile(0.95, 0.008))))),
            new MetricFamily(
                "jvm",
                MetricType.INFO,
                null,
                List.of(
                    new DataPoint(
                        Map.of(
                            "runtime",
                            "OpenJDK Runtime Environment",
                            "vendor",
                            "Microsoft",
                            "version",
                            "25.0.3+9-LTS"),
                        null,
                        null,
                        null,
                        null,
                        null)))));
  }

  private static void assertBadRequest(
      ThrowableAssert.ThrowingCallable action, String expectedFragment) {
    assertThatThrownBy(action)
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(expectedFragment)
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  void roundTripKeepsEveryTypeBucketAndQuantile() {
    MetricsSnapshot original = sampleSnapshot();

    ObjectNode json = MetricsSnapshotJson.toJson(original, MAPPER);
    MetricsSnapshot read = MetricsSnapshotJson.read(json);

    assertThat(read).isEqualTo(original);

    assertThat(MetricsSnapshotJson.toJson(read, MAPPER)).isEqualTo(json);
  }

  @Test
  void nonFiniteValuesTravelAsStrings() {
    MetricsSnapshot snapshot =
        new MetricsSnapshot(
            1,
            List.of(
                new MetricFamily(
                    "g_nan",
                    MetricType.GAUGE,
                    null,
                    List.of(new DataPoint(Map.of(), Double.NaN, null, null, null, null))),
                new MetricFamily(
                    "g_inf",
                    MetricType.GAUGE,
                    null,
                    List.of(
                        new DataPoint(Map.of(), Double.POSITIVE_INFINITY, null, null, null, null))),
                new MetricFamily(
                    "s_ninf",
                    MetricType.SUMMARY,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of(),
                            null,
                            1L,
                            Double.NEGATIVE_INFINITY,
                            null,
                            List.of(new Quantile(0.5, 1.0)))))));
    ObjectNode json = MetricsSnapshotJson.toJson(snapshot, MAPPER);

    JsonNode nanValue = json.get("families").get(0).get("points").get(0).get("value");
    assertThat(nanValue.isTextual()).as("NaN must travel as a JSON string").isTrue();
    assertThat(nanValue.asText()).isEqualTo("NaN");
    JsonNode infValue = json.get("families").get(1).get("points").get(0).get("value");
    assertThat(infValue.isTextual()).as("+Inf must travel as a JSON string").isTrue();
    assertThat(infValue.asText()).isEqualTo("+Inf");
    JsonNode ninfSum = json.get("families").get(2).get("points").get(0).get("sum");
    assertThat(ninfSum.isTextual()).as("-Inf must travel as a JSON string").isTrue();
    assertThat(ninfSum.asText()).isEqualTo("-Inf");

    MetricsSnapshot read = MetricsSnapshotJson.read(json);
    assertThat(read.families().get(0).points().get(0).value().isNaN()).isTrue();
    assertThat(read.families().get(1).points().get(0).value()).isPositive().isInfinite();
    assertThat(read.families().get(2).points().get(0).sum()).isNegative().isInfinite();
  }

  @Test
  void counterFamilyNameHasNoTypeSuffix() {
    MetricsSnapshot snapshot =
        new MetricsSnapshot(
            1,
            List.of(
                new MetricFamily(
                    "executor_completed_tasks",
                    MetricType.COUNTER,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of("name", "taskScheduler"), 37.0, null, null, null, null)))));

    ObjectNode json = MetricsSnapshotJson.toJson(snapshot, MAPPER);

    assertThat(json.get("families").get(0).get("name").asText())
        .isEqualTo("executor_completed_tasks");
  }

  @Test
  void readRejectsUnknownFieldAtEveryLevel() {
    ObjectNode topLevel = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    topLevel.put("bogus", 1);
    assertBadRequest(() -> MetricsSnapshotJson.read(topLevel), "unknown field");

    ObjectNode familyLevel = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) familyLevel.get("families").get(0)).put("unit", "seconds");
    assertBadRequest(() -> MetricsSnapshotJson.read(familyLevel), "unknown field");

    ObjectNode pointLevel = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) pointLevel.get("families").get(0).get("points").get(0)).put("created", 1);
    assertBadRequest(() -> MetricsSnapshotJson.read(pointLevel), "unknown field");
  }

  @Test
  void readRejectsUnknownTypeAndNonIntegralCount() {
    ObjectNode unknownType = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) unknownType.get("families").get(0)).put("type", "untyped");
    assertBadRequest(() -> MetricsSnapshotJson.read(unknownType), "unknown metric type");

    ObjectNode fractionalCount = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) fractionalCount.get("families").get(2).get("points").get(0)).put("count", 1.5);
    assertBadRequest(() -> MetricsSnapshotJson.read(fractionalCount), "integer");
  }

  @Test
  void readRejectsMissingRequiredMembers() {
    ObjectNode missingFamilies = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    missingFamilies.remove("families");
    assertBadRequest(() -> MetricsSnapshotJson.read(missingFamilies), "families");

    ObjectNode missingName = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) missingName.get("families").get(0)).remove("name");
    assertBadRequest(() -> MetricsSnapshotJson.read(missingName), "name");

    ObjectNode missingType = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) missingType.get("families").get(0)).remove("type");
    assertBadRequest(() -> MetricsSnapshotJson.read(missingType), "type");

    ObjectNode missingLabels = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) missingLabels.get("families").get(0).get("points").get(0)).remove("labels");
    assertBadRequest(() -> MetricsSnapshotJson.read(missingLabels), "labels");
  }

  @Test
  void readRejectsSchemaVersionOutOfRangeOfInt() {
    ObjectNode json = MAPPER.createObjectNode();
    json.put("schemaVersion", new BigInteger("4294967297"));
    json.putArray("families");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "32-bit");
  }

  @Test
  void readRejectsCountOutOfRangeOfLong() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) json.get("families").get(2).get("points").get(0))
        .put("count", new BigInteger("9223372036854775808"));
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "64-bit");
  }

  @Test
  void readRejectsNonObjectSnapshot() {
    assertBadRequest(
        () -> MetricsSnapshotJson.read(MAPPER.createArrayNode()), "snapshot must be a JSON object");
    assertBadRequest(
        () -> MetricsSnapshotJson.read(MAPPER.getNodeFactory().textNode("x")),
        "snapshot must be a JSON object");
  }

  @Test
  void readRejectsNonIntegerSchemaVersion() {
    ObjectNode textual = MAPPER.createObjectNode();
    textual.put("schemaVersion", "1");
    textual.putArray("families");
    assertBadRequest(() -> MetricsSnapshotJson.read(textual), "schemaVersion must be an integer");

    ObjectNode fractional = MAPPER.createObjectNode();
    fractional.put("schemaVersion", 1.5);
    fractional.putArray("families");
    assertBadRequest(
        () -> MetricsSnapshotJson.read(fractional), "schemaVersion must be an integer");
  }

  @Test
  void readRejectsNonObjectFamily() {
    ObjectNode json = MAPPER.createObjectNode();
    json.put("schemaVersion", 1);
    json.putArray("families").add("not-an-object");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "metric family must be a JSON object");
  }

  @Test
  void readRejectsNonStringHelp() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode family = (ObjectNode) json.get("families").get(0);
    family.put("help", 123);
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "help must be a string");
  }

  @Test
  void readRejectsNonArrayPoints() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode family = (ObjectNode) json.get("families").get(0);
    family.putObject("points");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "points must be an array");
  }

  @Test
  void readRejectsNonObjectPoint() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode points = (ObjectNode) json.get("families").get(0);
    points.putArray("points").add("not-an-object");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "data point must be a JSON object");
  }

  @Test
  void readRejectsNonStringLabelValue() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode labels = (ObjectNode) json.get("families").get(0).get("points").get(0).get("labels");
    labels.put("name", 42);
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "label values must be strings");
  }

  @Test
  void readRejectsNonArrayBuckets() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(2).get("points").get(0);
    point.putObject("buckets");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "buckets must be an array");
  }

  @Test
  void readRejectsBucketNotAPair() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(2).get("points").get(0);
    point.putArray("buckets").add("not-an-array");
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json),
        "each bucket must be a [upperBound, cumulativeCount] pair");
  }

  @Test
  void readRejectsBucketUpperBoundNotANumber() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(2).get("points").get(0);
    ArrayNode bucket = point.putArray("buckets").addArray();
    bucket.add("not-a-number");
    bucket.add(1);
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json), "bucket upper bound must be a finite number");
  }

  @Test
  void readRejectsBucketCumulativeCountNotAnInteger() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(2).get("points").get(0);
    ArrayNode bucket = point.putArray("buckets").addArray();
    bucket.add(0.001);
    bucket.add(1.5);
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json), "bucket cumulativeCount must be an integer");
  }

  @Test
  void readRejectsNonArrayQuantiles() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(5).get("points").get(0);
    point.putObject("quantiles");
    assertBadRequest(() -> MetricsSnapshotJson.read(json), "quantiles must be an array");
  }

  @Test
  void readRejectsQuantileNotAPair() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(5).get("points").get(0);
    point.putArray("quantiles").add("not-an-array");
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json), "each quantile must be a [phi, value] pair");
  }

  @Test
  void readRejectsQuantilePhiNotANumber() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(5).get("points").get(0);
    ArrayNode quantile = point.putArray("quantiles").addArray();
    quantile.add("not-a-number");
    quantile.add(1.0);
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json), "quantile phi must be a number in (0, 1]");
  }

  @Test
  void readRejectsValueTokensOutsideTheNumberOrSpecialStringSet() {
    ObjectNode textToken = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) textToken.get("families").get(0).get("points").get(0)).put("value", "junk");
    assertBadRequest(() -> MetricsSnapshotJson.read(textToken), "got: junk");

    ObjectNode booleanToken = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ((ObjectNode) booleanToken.get("families").get(0).get("points").get(0)).put("value", true);
    assertBadRequest(() -> MetricsSnapshotJson.read(booleanToken), "must be a number or one of");
  }

  @Test
  void nonFiniteTokensTravelInsideBucketAndQuantileArrays() {
    MetricsSnapshot snapshot =
        new MetricsSnapshot(
            1,
            List.of(
                new MetricFamily(
                    "h_nonfinite",
                    MetricType.HISTOGRAM,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of(),
                            null,
                            3L,
                            null,
                            List.of(
                                new Bucket(Double.NaN, 1),
                                new Bucket(Double.POSITIVE_INFINITY, 2),
                                new Bucket(Double.NEGATIVE_INFINITY, 3)),
                            null))),
                new MetricFamily(
                    "s_nonfinite",
                    MetricType.SUMMARY,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of(),
                            null,
                            null,
                            null,
                            null,
                            List.of(
                                new Quantile(Double.NaN, Double.NaN),
                                new Quantile(0.5, Double.POSITIVE_INFINITY),
                                new Quantile(1.0, Double.NEGATIVE_INFINITY)))))));
    ObjectNode json = MetricsSnapshotJson.toJson(snapshot, MAPPER);

    JsonNode buckets = json.get("families").get(0).get("points").get(0).get("buckets");
    assertThat(buckets.get(0).get(0).asText()).isEqualTo("NaN");
    assertThat(buckets.get(1).get(0).asText()).isEqualTo("+Inf");
    assertThat(buckets.get(2).get(0).asText()).isEqualTo("-Inf");
    JsonNode quantiles = json.get("families").get(1).get("points").get(0).get("quantiles");
    assertThat(quantiles.get(0).get(0).asText()).isEqualTo("NaN");
    assertThat(quantiles.get(0).get(1).asText()).isEqualTo("NaN");
    assertThat(quantiles.get(1).get(1).asText()).isEqualTo("+Inf");
    assertThat(quantiles.get(2).get(1).asText()).isEqualTo("-Inf");
  }

  @Test
  void nonFiniteQuantileValueStringsReadBackAsDoubles() {
    ObjectNode json = MAPPER.createObjectNode();
    json.put("schemaVersion", 1);
    ObjectNode family = json.putArray("families").addObject();
    family.put("name", "s_nonfinite");
    family.put("type", "summary");
    ObjectNode point = family.putArray("points").addObject();
    point.putObject("labels");
    ArrayNode quantiles = point.putArray("quantiles");
    quantiles.addArray().add(0.5).add("NaN");
    quantiles.addArray().add(0.75).add("+Inf");
    quantiles.addArray().add(1.0).add("-Inf");

    MetricsSnapshot read = MetricsSnapshotJson.read(json);
    assertThat(read.families().get(0).points().get(0).quantiles().get(0).value()).isNaN();
    assertThat(read.families().get(0).points().get(0).quantiles().get(1).value())
        .isPositive()
        .isInfinite();
    assertThat(read.families().get(0).points().get(0).quantiles().get(2).value())
        .isNegative()
        .isInfinite();
  }

  @Test
  void readRejectsNonFiniteBucketUpperBoundString() {
    ObjectNode json = MetricsSnapshotJson.toJson(sampleSnapshot(), MAPPER);
    ObjectNode point = (ObjectNode) json.get("families").get(2).get("points").get(0);
    ArrayNode bucket = point.putArray("buckets").addArray();
    bucket.add("NaN");
    bucket.add(1);
    assertBadRequest(
        () -> MetricsSnapshotJson.read(json), "bucket upper bound must be a finite number");
  }

  @Test
  void compactConstructorsNormalizeNullListsToEmpty() {
    assertThat(new MetricFamily("g", MetricType.GAUGE, null, null).points()).isEmpty();
    assertThat(new MetricsSnapshot(1, null).families()).isEmpty();
  }
}
