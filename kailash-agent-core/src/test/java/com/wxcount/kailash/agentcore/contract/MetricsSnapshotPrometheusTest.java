/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import io.prometheus.metrics.config.EscapingScheme;
import io.prometheus.metrics.expositionformats.PrometheusTextFormatWriter;
import io.prometheus.metrics.model.registry.Collector;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.ClassicHistogramBuckets;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.Exemplars;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.InfoSnapshot;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshots;
import io.prometheus.metrics.model.snapshots.Quantiles;
import io.prometheus.metrics.model.snapshots.StateSetSnapshot;
import io.prometheus.metrics.model.snapshots.SummarySnapshot;
import io.prometheus.metrics.model.snapshots.UnknownSnapshot;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsSnapshotPrometheusTest {

  private static final String SOURCE = "agent-x";

  private static PrometheusRegistry sampleRegistry() {
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(
        collector(
            new CounterSnapshot(
                new MetricMetadata("exec_tasks", "Executed tasks"),
                List.of(
                    new CounterSnapshot.CounterDataPointSnapshot(
                        37.0, Labels.of("name", "taskScheduler"), null, 0L)))));
    registry.register(
        collector(
            new GaugeSnapshot(
                new MetricMetadata("mem_used", null),
                List.of(
                    new GaugeSnapshot.GaugeDataPointSnapshot(
                        34866816.0, Labels.of("area", "heap"), null)))));
    registry.register(
        collector(
            new HistogramSnapshot(
                new MetricMetadata("req_seconds", null),
                List.of(
                    new HistogramSnapshot.HistogramDataPointSnapshot(
                        ClassicHistogramBuckets.of(
                            new double[] {0.001, 0.005, Double.POSITIVE_INFINITY},
                            new long[] {12, 28, 5}),
                        4.1,
                        Labels.of("op", "acquire"),
                        Exemplars.EMPTY,
                        0L)))));
    registry.register(
        collector(
            new HistogramSnapshot(
                true,
                new MetricMetadata("inflight_seconds", null),
                List.of(
                    new HistogramSnapshot.HistogramDataPointSnapshot(
                        ClassicHistogramBuckets.of(
                            new double[] {0.5, Double.POSITIVE_INFINITY}, new long[] {2, 3}),
                        1.25,
                        Labels.EMPTY,
                        Exemplars.EMPTY,
                        0L)))));
    registry.register(
        collector(
            new SummarySnapshot(
                new MetricMetadata("gc_pause", null),
                List.of(
                    new SummarySnapshot.SummaryDataPointSnapshot(
                        2L,
                        0.009,
                        Quantiles.of(
                            new io.prometheus.metrics.model.snapshots.Quantile(0.5, 0.003),
                            new io.prometheus.metrics.model.snapshots.Quantile(0.95, 0.008)),
                        Labels.of("gc", "G1 Young Generation"),
                        Exemplars.EMPTY,
                        0L)))));
    registry.register(
        collector(
            new InfoSnapshot(
                new MetricMetadata("build", null),
                List.of(new InfoSnapshot.InfoDataPointSnapshot(Labels.of("version", "1.0"))))));
    registry.register(
        collector(
            new StateSetSnapshot(
                new MetricMetadata("task_state", "Task state"),
                List.of(
                    new StateSetSnapshot.StateSetDataPointSnapshot(
                        new String[] {"on", "off"}, new boolean[] {true, false}, Labels.EMPTY)))));
    registry.register(
        collector(
            new UnknownSnapshot(
                new MetricMetadata("legacy_thing", null),
                List.of(new UnknownSnapshot.UnknownDataPointSnapshot(7.5, Labels.EMPTY, null)))));
    return registry;
  }

  private static Collector collector(MetricSnapshot snapshot) {
    return () -> snapshot;
  }

  private static Map<String, MetricFamily> familiesByName(MetricsSnapshot snapshot) {
    Map<String, MetricFamily> byName = new LinkedHashMap<>();
    snapshot.families().forEach(family -> byName.put(family.name(), family));
    return byName;
  }

  private static Map<String, String> labelsMap(DataPoint point) {
    return point.labels();
  }

  private static List<String> textLines(MetricSnapshots snapshots) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrometheusTextFormatWriter.create().write(out, snapshots, EscapingScheme.DEFAULT);
    String text = out.toString(StandardCharsets.UTF_8);
    return new ArrayList<>(Arrays.asList(text.split("\n")));
  }

  private static List<String> normalize(List<String> lines) {
    List<String> result = new ArrayList<>();
    for (String line : lines) {
      if (line.startsWith("# TYPE ") && line.endsWith(" untyped")) {
        line = line.substring(0, line.length() - " untyped".length()) + " gauge";
      }
      if (line.startsWith("#")) {
        result.add(line);
        continue;
      }
      String stripped =
          line.replace("{kailash_source=\"" + SOURCE + "\"}", "")
              .replace("kailash_source=\"" + SOURCE + "\",", "")
              .replace(",kailash_source=\"" + SOURCE + "\"", "");
      int valueStart = stripped.lastIndexOf(' ');
      String head = stripped.substring(0, valueStart);
      double value = Double.parseDouble(stripped.substring(valueStart + 1));
      result.add(head + " " + Double.toString(value));
    }
    return result;
  }

  @Test
  void fromRegistryMapsClientJavaTypesToWireTypes() {
    MetricsSnapshot snapshot = MetricsSnapshotPrometheus.fromRegistry(sampleRegistry());
    Map<String, MetricFamily> families = familiesByName(snapshot);

    assertThat(families)
        .containsOnlyKeys(
            "exec_tasks",
            "mem_used",
            "req_seconds",
            "inflight_seconds",
            "gc_pause",
            "build",
            "task_state",
            "legacy_thing");

    MetricFamily counter = families.get("exec_tasks");
    assertThat(counter.type()).isEqualTo(MetricType.COUNTER);
    assertThat(counter.points().get(0).value()).isEqualTo(37.0);
    assertThat(labelsMap(counter.points().get(0))).containsEntry("name", "taskScheduler");

    MetricFamily gauge = families.get("mem_used");
    assertThat(gauge.type()).isEqualTo(MetricType.GAUGE);
    assertThat(gauge.points().get(0).value()).isEqualTo(34866816.0);

    MetricFamily histogram = families.get("req_seconds");
    assertThat(histogram.type()).isEqualTo(MetricType.HISTOGRAM);
    DataPoint histogramPoint = histogram.points().get(0);
    assertThat(histogramPoint.count()).isEqualTo(45L);
    assertThat(histogramPoint.sum()).isEqualTo(4.1);

    assertThat(histogramPoint.buckets())
        .containsExactly(new Bucket(0.001, 12), new Bucket(0.005, 40));
    assertThat(histogramPoint.buckets())
        .allSatisfy(bucket -> assertThat(bucket.upperBound()).isFinite());

    MetricFamily gaugeHistogram = families.get("inflight_seconds");
    assertThat(gaugeHistogram.type()).isEqualTo(MetricType.GAUGE_HISTOGRAM);
    assertThat(gaugeHistogram.points().get(0).count()).isEqualTo(5L);
    assertThat(gaugeHistogram.points().get(0).buckets()).containsExactly(new Bucket(0.5, 2));

    MetricFamily summary = families.get("gc_pause");
    assertThat(summary.type()).isEqualTo(MetricType.SUMMARY);
    assertThat(summary.points().get(0).count()).isEqualTo(2L);
    assertThat(summary.points().get(0).quantiles())
        .containsExactly(new Quantile(0.5, 0.003), new Quantile(0.95, 0.008));

    MetricFamily info = families.get("build");
    assertThat(info.type()).isEqualTo(MetricType.INFO);
    assertThat(labelsMap(info.points().get(0))).containsEntry("version", "1.0");
    assertThat(info.points().get(0).value()).isNull();
    assertThat(info.points().get(0).count()).isNull();
    assertThat(info.points().get(0).sum()).isNull();

    MetricFamily stateset = families.get("task_state");
    assertThat(stateset.type()).isEqualTo(MetricType.GAUGE);
    assertThat(stateset.points()).hasSize(2);
    assertThat(stateset.points())
        .anySatisfy(
            point -> {
              assertThat(labelsMap(point)).containsEntry("task_state", "on");
              assertThat(point.value()).isEqualTo(1.0);
            })
        .anySatisfy(
            point -> {
              assertThat(labelsMap(point)).containsEntry("task_state", "off");
              assertThat(point.value()).isEqualTo(0.0);
            });

    MetricFamily untyped = families.get("legacy_thing");
    assertThat(untyped.type()).isEqualTo(MetricType.GAUGE);
    assertThat(untyped.points().get(0).value()).isEqualTo(7.5);
  }

  @Test
  void toPrometheusAddsSourceLabelAndReplacesIncomingOne() {
    MetricsSnapshot snapshot =
        new MetricsSnapshot(
            1,
            List.of(
                new MetricFamily(
                    "exec_tasks",
                    MetricType.COUNTER,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of("name", "taskScheduler"), 37.0, null, null, null, null))),
                new MetricFamily(
                    "mem_used",
                    MetricType.GAUGE,
                    null,
                    List.of(
                        new DataPoint(Map.of("area", "heap"), 34866816.0, null, null, null, null))),
                new MetricFamily(
                    "req_seconds",
                    MetricType.HISTOGRAM,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of("op", "acquire", "kailash_source", "spoofed"),
                            null,
                            45L,
                            4.1,
                            List.of(new Bucket(0.001, 12), new Bucket(0.005, 40)),
                            null))),
                new MetricFamily(
                    "inflight_seconds",
                    MetricType.GAUGE_HISTOGRAM,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of(), null, 5L, 1.25, List.of(new Bucket(0.5, 2)), null))),
                new MetricFamily(
                    "gc_pause",
                    MetricType.SUMMARY,
                    null,
                    List.of(
                        new DataPoint(
                            Map.of("gc", "G1 Young Generation"),
                            null,
                            2L,
                            0.009,
                            null,
                            List.of(new Quantile(0.5, 0.003), new Quantile(0.95, 0.008))))),
                new MetricFamily(
                    "build",
                    MetricType.INFO,
                    null,
                    List.of(
                        new DataPoint(Map.of("version", "1.0"), null, null, null, null, null)))));

    List<MetricSnapshot> converted = MetricsSnapshotPrometheus.toPrometheus(snapshot, "agent-a");
    Map<String, MetricSnapshot> byName = new LinkedHashMap<>();
    converted.forEach(metric -> byName.put(metric.getMetadata().getPrometheusName(), metric));

    assertThat(byName.get("exec_tasks")).isInstanceOf(CounterSnapshot.class);
    assertThat(byName.get("mem_used")).isInstanceOf(GaugeSnapshot.class);
    assertThat(byName.get("build")).isInstanceOf(InfoSnapshot.class);

    HistogramSnapshot histogram = (HistogramSnapshot) byName.get("req_seconds");
    HistogramSnapshot.HistogramDataPointSnapshot histogramPoint = histogram.getDataPoints().get(0);
    assertThat(histogramPoint.getLabels().get("kailash_source")).isEqualTo("agent-a");

    histogramPoint
        .getLabels()
        .forEach(label -> assertThat(label.getValue()).isNotEqualTo("spoofed"));

    ClassicHistogramBuckets buckets = histogramPoint.getClassicBuckets();
    assertThat(buckets.size()).isEqualTo(3);
    assertThat(buckets.getUpperBound(0)).isEqualTo(0.001);
    assertThat(buckets.getCount(0)).isEqualTo(12L);
    assertThat(buckets.getUpperBound(1)).isEqualTo(0.005);
    assertThat(buckets.getCount(1)).isEqualTo(28L);
    assertThat(buckets.getUpperBound(2)).isEqualTo(Double.POSITIVE_INFINITY);
    assertThat(buckets.getCount(2)).isEqualTo(5L);
    assertThat(histogramPoint.getCount()).isEqualTo(45L);

    HistogramSnapshot gaugeHistogram = (HistogramSnapshot) byName.get("inflight_seconds");
    assertThat(gaugeHistogram.isGaugeHistogram()).isTrue();

    SummarySnapshot summary = (SummarySnapshot) byName.get("gc_pause");
    SummarySnapshot.SummaryDataPointSnapshot summaryPoint = summary.getDataPoints().get(0);
    assertThat(summaryPoint.getQuantiles().get(0).getQuantile()).isEqualTo(0.5);
    assertThat(summaryPoint.getQuantiles().get(0).getValue()).isEqualTo(0.003);
    assertThat(summaryPoint.getQuantiles().get(1).getQuantile()).isEqualTo(0.95);
    assertThat(summaryPoint.getQuantiles().get(1).getValue()).isEqualTo(0.008);
    assertThat(summaryPoint.getLabels().get("kailash_source")).isEqualTo("agent-a");
  }

  @Test
  void roundTripThroughPrometheusTextIsLossless() throws IOException {
    PrometheusRegistry registry = sampleRegistry();

    List<String> original = normalize(textLines(registry.scrape()));

    MetricsSnapshot snapshot = MetricsSnapshotPrometheus.fromRegistry(registry);
    List<MetricSnapshot> converted = MetricsSnapshotPrometheus.toPrometheus(snapshot, SOURCE);
    List<String> roundTripped = normalize(textLines(new MetricSnapshots(converted)));

    assertThat(roundTripped).containsExactlyElementsOf(original);
  }

  @org.junit.jupiter.api.Test
  void toPrometheusSkipsFamiliesWithoutPoints() {
    MetricsSnapshot snapshot =
        new MetricsSnapshot(
            1,
            java.util.List.of(
                new MetricFamily(
                    "exported",
                    MetricType.GAUGE,
                    null,
                    java.util.List.of(
                        new DataPoint(java.util.Map.of(), 1.0, null, null, null, null))),
                new MetricFamily("empty", MetricType.GAUGE, null, java.util.List.of())));

    java.util.List<MetricSnapshot> converted =
        MetricsSnapshotPrometheus.toPrometheus(snapshot, SOURCE);

    assertThat(converted).hasSize(1);
    assertThat(converted.get(0).getMetadata().getPrometheusName()).isEqualTo("exported");
  }

  @org.junit.jupiter.api.Test
  void fromRegistryCarriesOptionalCountAndToleratesMissingSum() {
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(
        collector(
            new HistogramSnapshot(
                new MetricMetadata("h_counted", null),
                List.of(
                    new HistogramSnapshot.HistogramDataPointSnapshot(
                        ClassicHistogramBuckets.of(
                            new double[] {1.0, Double.POSITIVE_INFINITY}, new long[] {5, 7}),
                        0,
                        12L,
                        42.0,
                        io.prometheus.metrics.model.snapshots.NativeHistogramBuckets.EMPTY,
                        io.prometheus.metrics.model.snapshots.NativeHistogramBuckets.EMPTY,
                        0.001,
                        Labels.EMPTY,
                        Exemplars.EMPTY,
                        0L)))));
    registry.register(
        collector(
            new HistogramSnapshot(
                new MetricMetadata("h_nosum", null),
                List.of(
                    HistogramSnapshot.HistogramDataPointSnapshot.builder()
                        .classicHistogramBuckets(
                            ClassicHistogramBuckets.of(
                                new double[] {1.0, Double.POSITIVE_INFINITY}, new long[] {5, 7}))
                        .exemplars(Exemplars.EMPTY)
                        .build()))));

    MetricsSnapshot snapshot = MetricsSnapshotPrometheus.fromRegistry(registry);
    Map<String, MetricFamily> byName = familiesByName(snapshot);

    assertThat(byName.get("h_counted").points().get(0).count()).isEqualTo(12L);
    assertThat(byName.get("h_nosum").points().get(0).sum()).isNull();
  }
}
