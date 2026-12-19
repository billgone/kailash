/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

public final class MetricsSnapshotJson {

  public static final int SCHEMA_VERSION = 1;

  private static final String NAN = "NaN";
  private static final String POSITIVE_INF = "+Inf";
  private static final String NEGATIVE_INF = "-Inf";

  private static final Set<String> SNAPSHOT_FIELDS = Set.of("schemaVersion", "families");
  private static final Set<String> FAMILY_FIELDS = Set.of("name", "type", "help", "points");
  private static final Set<String> POINT_FIELDS =
      Set.of("labels", "value", "count", "sum", "buckets", "quantiles");

  private MetricsSnapshotJson() {}

  public static ObjectNode toJson(MetricsSnapshot snapshot, ObjectMapper mapper) {
    ObjectNode root = mapper.createObjectNode();
    root.put("schemaVersion", snapshot.schemaVersion());
    ArrayNode families = root.putArray("families");
    for (MetricFamily family : snapshot.families()) {
      ObjectNode familyNode = families.addObject();
      familyNode.put("name", family.name());
      familyNode.put("type", family.type().wireName());
      if (family.help() != null) {
        familyNode.put("help", family.help());
      }
      ArrayNode points = familyNode.putArray("points");
      for (DataPoint point : family.points()) {
        writePoint(points.addObject(), point);
      }
    }
    return root;
  }

  public static MetricsSnapshot read(JsonNode node) {
    if (!node.isObject()) {
      throw badArgument("snapshot must be a JSON object");
    }
    rejectUnknownFields(node, SNAPSHOT_FIELDS, "snapshot");
    JsonNode schemaVersion = node.get("schemaVersion");
    if (schemaVersion == null || !schemaVersion.isIntegralNumber()) {
      throw badArgument("schemaVersion must be an integer");
    }

    BigInteger version = schemaVersion.bigIntegerValue();
    if (version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0
        || version.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) < 0) {
      throw badArgument(
          "schemaVersion "
              + version
              + " cannot be represented as a 32-bit integer; the snapshot is rejected");
    }
    JsonNode families = node.get("families");
    if (families == null || !families.isArray()) {
      throw badArgument("families must be an array");
    }
    List<MetricFamily> decodedFamilies = new ArrayList<>();
    for (JsonNode familyNode : families) {
      decodedFamilies.add(readFamily(familyNode));
    }
    return new MetricsSnapshot(version.intValue(), decodedFamilies);
  }

  private static MetricFamily readFamily(JsonNode node) {
    if (!node.isObject()) {
      throw badArgument("metric family must be a JSON object");
    }
    rejectUnknownFields(node, FAMILY_FIELDS, "metric family");
    JsonNode name = node.get("name");
    if (name == null || !name.isTextual()) {
      throw badArgument("metric family name must be a string");
    }
    JsonNode type = node.get("type");
    if (type == null || !type.isTextual()) {
      throw badArgument("metric family type must be a string");
    }
    MetricType metricType = MetricType.fromWireName(type.asText());
    JsonNode help = node.get("help");
    if (help != null && !help.isTextual()) {
      throw badArgument("metric family help must be a string");
    }
    JsonNode points = node.get("points");
    if (points == null || !points.isArray()) {
      throw badArgument("metric family points must be an array");
    }
    List<DataPoint> decodedPoints = new ArrayList<>();
    for (JsonNode pointNode : points) {
      decodedPoints.add(readPoint(pointNode));
    }
    return new MetricFamily(
        name.asText(), metricType, help == null ? null : help.asText(), decodedPoints);
  }

  private static DataPoint readPoint(JsonNode node) {
    if (!node.isObject()) {
      throw badArgument("data point must be a JSON object");
    }
    rejectUnknownFields(node, POINT_FIELDS, "data point");
    JsonNode labels = node.get("labels");
    if (labels == null || !labels.isObject()) {
      throw badArgument("data point labels must be a JSON object");
    }

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<String, String> decodedLabels = new LinkedHashMap<>();
    for (Map.Entry<String, JsonNode> label : labels.properties()) {
      JsonNode value = label.getValue();
      if (!value.isTextual()) {
        throw badArgument("label values must be strings, label " + label.getKey());
      }
      decodedLabels.put(label.getKey(), value.asText());
    }
    JsonNode buckets = node.get("buckets");
    List<Bucket> decodedBuckets = new ArrayList<>();
    if (buckets != null) {
      if (!buckets.isArray()) {
        throw badArgument("buckets must be an array");
      }
      for (JsonNode bucketNode : buckets) {
        if (!bucketNode.isArray() || bucketNode.size() != 2) {
          throw badArgument("each bucket must be a [upperBound, cumulativeCount] pair");
        }
        JsonNode upperBound = bucketNode.get(0);
        JsonNode cumulativeCount = bucketNode.get(1);
        if (!upperBound.isNumber()) {
          throw badArgument("bucket upper bound must be a finite number");
        }
        if (!cumulativeCount.isIntegralNumber()) {
          throw badArgument("bucket cumulativeCount must be an integer");
        }
        decodedBuckets.add(
            new Bucket(
                upperBound.asDouble(), readLongValue(cumulativeCount, "bucket cumulativeCount")));
      }
    }
    JsonNode quantiles = node.get("quantiles");
    List<Quantile> decodedQuantiles = new ArrayList<>();
    if (quantiles != null) {
      if (!quantiles.isArray()) {
        throw badArgument("quantiles must be an array");
      }
      for (JsonNode quantileNode : quantiles) {
        if (!quantileNode.isArray() || quantileNode.size() != 2) {
          throw badArgument("each quantile must be a [phi, value] pair");
        }
        JsonNode phi = quantileNode.get(0);
        if (!phi.isNumber()) {
          throw badArgument("quantile phi must be a number in (0, 1]");
        }
        decodedQuantiles.add(
            new Quantile(phi.asDouble(), readNumberValue(quantileNode.get(1), "quantile value")));
      }
    }
    return new DataPoint(
        decodedLabels,
        readNumber(node, "value"),
        readCount(node, "count"),
        readNumber(node, "sum"),
        decodedBuckets,
        decodedQuantiles);
  }

  private static void writePoint(ObjectNode node, DataPoint point) {
    ObjectNode labels = node.putObject("labels");
    point.labels().forEach(labels::put);
    writeNumber(node, "value", point.value());
    if (point.count() != null) {
      node.put("count", point.count());
    }
    writeNumber(node, "sum", point.sum());
    if (!point.buckets().isEmpty()) {
      ArrayNode buckets = node.putArray("buckets");
      for (Bucket bucket : point.buckets()) {
        ArrayNode pair = buckets.addArray();
        writeNumberToken(pair, bucket.upperBound());
        pair.add(bucket.cumulativeCount());
      }
    }
    if (!point.quantiles().isEmpty()) {
      ArrayNode quantiles = node.putArray("quantiles");
      for (Quantile quantile : point.quantiles()) {
        ArrayNode pair = quantiles.addArray();
        writeNumberToken(pair, quantile.phi());
        writeNumberToken(pair, quantile.value());
      }
    }
  }

  private static Double readNumber(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null ? null : readNumberValue(value, field);
  }

  private static double readNumberValue(JsonNode value, String field) {
    if (value.isNumber()) {
      return value.asDouble();
    }
    if (value.isTextual()) {
      switch (value.asText()) {
        case NAN:
          return Double.NaN;
        case POSITIVE_INF:
          return Double.POSITIVE_INFINITY;
        case NEGATIVE_INF:
          return Double.NEGATIVE_INFINITY;
        default:
          throw badArgument(
              field
                  + " must be a number or one of the strings \"NaN\"/\"+Inf\"/\"-Inf\", got: "
                  + value.asText());
      }
    }
    throw badArgument(field + " must be a number or one of the strings \"NaN\"/\"+Inf\"/\"-Inf\"");
  }

  private static Long readCount(JsonNode node, String field) {
    JsonNode value = node.get(field);
    if (value == null) {
      return null;
    }
    if (!value.isIntegralNumber()) {
      throw badArgument(field + " must be an integer");
    }
    return readLongValue(value, field);
  }

  private static long readLongValue(JsonNode value, String field) {
    BigInteger integer = value.bigIntegerValue();
    if (integer.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
        || integer.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0) {
      throw badArgument(field + " " + integer + " exceeds the 64-bit integer range");
    }
    return integer.longValue();
  }

  private static void writeNumber(ObjectNode node, String field, Double value) {
    if (value == null) {
      return;
    }
    if (Double.isNaN(value)) {
      node.put(field, NAN);
    } else if (value == Double.POSITIVE_INFINITY) {
      node.put(field, POSITIVE_INF);
    } else if (value == Double.NEGATIVE_INFINITY) {
      node.put(field, NEGATIVE_INF);
    } else {
      node.put(field, value);
    }
  }

  private static void writeNumberToken(ArrayNode node, double value) {
    if (Double.isNaN(value)) {
      node.add(NAN);
    } else if (value == Double.POSITIVE_INFINITY) {
      node.add(POSITIVE_INF);
    } else if (value == Double.NEGATIVE_INFINITY) {
      node.add(NEGATIVE_INF);
    } else {
      node.add(value);
    }
  }

  private static void rejectUnknownFields(JsonNode node, Set<String> allowed, String context) {
    for (String field : node.propertyNames()) {
      if (!allowed.contains(field)) {
        throw badArgument("unknown field '" + field + "' in " + context);
      }
    }
  }

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
