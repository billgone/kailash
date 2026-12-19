/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.ClassicHistogramBuckets;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.DistributionDataPointSnapshot;
import io.prometheus.metrics.model.snapshots.Exemplars;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.InfoSnapshot;
import io.prometheus.metrics.model.snapshots.Label;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshots;
import io.prometheus.metrics.model.snapshots.Quantiles;
import io.prometheus.metrics.model.snapshots.StateSetSnapshot;
import io.prometheus.metrics.model.snapshots.SummarySnapshot;
import io.prometheus.metrics.model.snapshots.UnknownSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@SuppressWarnings("PMD.CouplingBetweenObjects")
public final class MetricsSnapshotPrometheus {

  static final String SOURCE_LABEL = "kailash_source";

  private MetricsSnapshotPrometheus() {}

  public static MetricsSnapshot fromRegistry(PrometheusRegistry registry) {
    MetricSnapshots scraped = registry.scrape();
    List<MetricFamily> families = new ArrayList<>();
    for (MetricSnapshot snapshot : scraped) {
      families.add(toFamily(snapshot));
    }
    return new MetricsSnapshot(MetricsSnapshotJson.SCHEMA_VERSION, families);
  }

  public static List<MetricSnapshot> toPrometheus(
      MetricsSnapshot snapshot, String sourceLabelValue) {
    List<MetricSnapshot> result = new ArrayList<>();
    for (MetricFamily family : snapshot.families()) {
      if (family.points().isEmpty()) {
        continue;
      }
      result.add(toModelSnapshot(family, sourceLabelValue));
    }
    return result;
  }

  private static MetricFamily toFamily(MetricSnapshot snapshot) {
    String name = snapshot.getMetadata().getPrometheusName();
    String help = snapshot.getMetadata().getHelp();
    if (snapshot instanceof CounterSnapshot counter) {
      return new MetricFamily(
          name, MetricType.COUNTER, help, counterPoints(counter.getDataPoints()));
    }
    if (snapshot instanceof GaugeSnapshot gauge) {
      return new MetricFamily(name, MetricType.GAUGE, help, gaugePoints(gauge.getDataPoints()));
    }
    if (snapshot instanceof HistogramSnapshot histogram) {
      MetricType type =
          histogram.isGaugeHistogram() ? MetricType.GAUGE_HISTOGRAM : MetricType.HISTOGRAM;
      List<DataPoint> points = new ArrayList<>();
      for (HistogramSnapshot.HistogramDataPointSnapshot dataPoint : histogram.getDataPoints()) {
        points.add(distributionPoint(dataPoint));
      }
      return new MetricFamily(name, type, help, points);
    }
    if (snapshot instanceof SummarySnapshot summary) {
      List<DataPoint> points = new ArrayList<>();
      for (SummarySnapshot.SummaryDataPointSnapshot dataPoint : summary.getDataPoints()) {
        points.add(summaryPoint(dataPoint));
      }
      return new MetricFamily(name, MetricType.SUMMARY, help, points);
    }
    if (snapshot instanceof InfoSnapshot info) {
      List<DataPoint> points = new ArrayList<>();
      for (InfoSnapshot.InfoDataPointSnapshot dataPoint : info.getDataPoints()) {
        points.add(new DataPoint(toLabels(dataPoint.getLabels()), null, null, null, null, null));
      }
      return new MetricFamily(name, MetricType.INFO, help, points);
    }
    if (snapshot instanceof StateSetSnapshot stateSet) {
      return new MetricFamily(name, MetricType.GAUGE, help, stateSetPoints(stateSet, name));
    }
    if (snapshot instanceof UnknownSnapshot unknown) {
      List<DataPoint> points = new ArrayList<>();
      for (UnknownSnapshot.UnknownDataPointSnapshot dataPoint : unknown.getDataPoints()) {
        points.add(
            new DataPoint(
                toLabels(dataPoint.getLabels()), dataPoint.getValue(), null, null, null, null));
      }
      return new MetricFamily(name, MetricType.GAUGE, help, points);
    }

    throw new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "unsupported metric snapshot type: " + snapshot.getClass().getName());
  }

  private static List<DataPoint> counterPoints(
      List<CounterSnapshot.CounterDataPointSnapshot> dataPoints) {
    List<DataPoint> points = new ArrayList<>();
    for (CounterSnapshot.CounterDataPointSnapshot dataPoint : dataPoints) {
      points.add(
          new DataPoint(
              toLabels(dataPoint.getLabels()), dataPoint.getValue(), null, null, null, null));
    }
    return points;
  }

  private static List<DataPoint> gaugePoints(
      List<GaugeSnapshot.GaugeDataPointSnapshot> dataPoints) {
    List<DataPoint> points = new ArrayList<>();
    for (GaugeSnapshot.GaugeDataPointSnapshot dataPoint : dataPoints) {
      points.add(
          new DataPoint(
              toLabels(dataPoint.getLabels()), dataPoint.getValue(), null, null, null, null));
    }
    return points;
  }

  private static DataPoint distributionPoint(HistogramSnapshot.HistogramDataPointSnapshot dp) {
    List<Bucket> buckets = new ArrayList<>();
    ClassicHistogramBuckets classic = dp.getClassicBuckets();
    long cumulative = 0;
    for (int i = 0; i < classic.size(); i++) {
      double upperBound = classic.getUpperBound(i);
      if (Double.isInfinite(upperBound)) {

        continue;
      }
      cumulative += classic.getCount(i);
      buckets.add(new Bucket(upperBound, cumulative));
    }
    return new DataPoint(toLabels(dp.getLabels()), null, countOf(dp), sumOf(dp), buckets, null);
  }

  private static DataPoint summaryPoint(SummarySnapshot.SummaryDataPointSnapshot dp) {
    List<Quantile> quantiles = new ArrayList<>();
    Quantiles modelQuantiles = dp.getQuantiles();
    for (int i = 0; i < modelQuantiles.size(); i++) {
      quantiles.add(
          new Quantile(modelQuantiles.get(i).getQuantile(), modelQuantiles.get(i).getValue()));
    }
    return new DataPoint(toLabels(dp.getLabels()), null, countOf(dp), sumOf(dp), null, quantiles);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static List<DataPoint> stateSetPoints(StateSetSnapshot stateSet, String familyName) {
    List<DataPoint> points = new ArrayList<>();
    for (StateSetSnapshot.StateSetDataPointSnapshot dataPoint : stateSet.getDataPoints()) {
      Map<String, String> baseLabels = toLabels(dataPoint.getLabels());
      for (int i = 0; i < dataPoint.size(); i++) {
        Map<String, String> labels = new LinkedHashMap<>(baseLabels);

        labels.put(familyName, dataPoint.getName(i));
        points.add(new DataPoint(labels, dataPoint.isTrue(i) ? 1.0 : 0.0, null, null, null, null));
      }
    }
    return points;
  }

  private static MetricSnapshot toModelSnapshot(MetricFamily family, String sourceLabelValue) {
    MetricMetadata metadata = new MetricMetadata(family.name(), family.help(), null);
    return switch (family.type()) {
      case COUNTER -> {
        List<CounterSnapshot.CounterDataPointSnapshot> dataPoints = new ArrayList<>();
        for (DataPoint point : family.points()) {
          dataPoints.add(
              new CounterSnapshot.CounterDataPointSnapshot(
                  point.value(), labels(point, sourceLabelValue), null, 0L));
        }
        yield new CounterSnapshot(metadata, dataPoints);
      }
      case GAUGE -> {
        List<GaugeSnapshot.GaugeDataPointSnapshot> dataPoints = new ArrayList<>();
        for (DataPoint point : family.points()) {
          dataPoints.add(
              new GaugeSnapshot.GaugeDataPointSnapshot(
                  point.value(), labels(point, sourceLabelValue), null));
        }
        yield new GaugeSnapshot(metadata, dataPoints);
      }
      case HISTOGRAM, GAUGE_HISTOGRAM -> {
        List<HistogramSnapshot.HistogramDataPointSnapshot> dataPoints = new ArrayList<>();
        for (DataPoint point : family.points()) {
          dataPoints.add(
              new HistogramSnapshot.HistogramDataPointSnapshot(
                  classicBuckets(point),
                  point.sum(),
                  labels(point, sourceLabelValue),
                  Exemplars.EMPTY,
                  0L));
        }
        yield new HistogramSnapshot(
            family.type() == MetricType.GAUGE_HISTOGRAM, metadata, dataPoints);
      }
      case SUMMARY -> {
        List<SummarySnapshot.SummaryDataPointSnapshot> dataPoints = new ArrayList<>();
        for (DataPoint point : family.points()) {
          Quantiles.Builder quantiles = Quantiles.builder();
          for (Quantile quantile : point.quantiles()) {
            quantiles.quantile(quantile.phi(), quantile.value());
          }
          dataPoints.add(
              new SummarySnapshot.SummaryDataPointSnapshot(
                  point.count(),
                  point.sum(),
                  quantiles.build(),
                  labels(point, sourceLabelValue),
                  Exemplars.EMPTY,
                  0L));
        }
        yield new SummarySnapshot(metadata, dataPoints);
      }
      case INFO -> {
        List<InfoSnapshot.InfoDataPointSnapshot> dataPoints = new ArrayList<>();
        for (DataPoint point : family.points()) {
          dataPoints.add(new InfoSnapshot.InfoDataPointSnapshot(labels(point, sourceLabelValue)));
        }
        yield new InfoSnapshot(metadata, dataPoints);
      }
    };
  }

  private static ClassicHistogramBuckets classicBuckets(DataPoint point) {
    List<Bucket> buckets = point.buckets();
    double[] upperBounds = new double[buckets.size() + 1];
    long[] ownCounts = new long[buckets.size() + 1];
    long previousCumulative = 0;
    for (int i = 0; i < buckets.size(); i++) {
      Bucket bucket = buckets.get(i);
      upperBounds[i] = bucket.upperBound();
      ownCounts[i] = bucket.cumulativeCount() - previousCumulative;
      previousCumulative = bucket.cumulativeCount();
    }
    upperBounds[buckets.size()] = Double.POSITIVE_INFINITY;
    ownCounts[buckets.size()] = point.count() - previousCumulative;
    return ClassicHistogramBuckets.of(upperBounds, ownCounts);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Labels labels(DataPoint point, String sourceLabelValue) {
    Map<String, String> labels = new LinkedHashMap<>(point.labels());
    labels.remove(SOURCE_LABEL);
    labels.put(SOURCE_LABEL, sourceLabelValue);
    List<String> names = new ArrayList<>(labels.keySet());
    List<String> values = new ArrayList<>(labels.values());
    return Labels.of(names, values);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, String> toLabels(Labels labels) {
    Map<String, String> result = new LinkedHashMap<>();
    for (Label label : labels) {
      result.put(label.getName(), label.getValue());
    }
    return result;
  }

  private static Long countOf(DistributionDataPointSnapshot dataPoint) {
    return dataPoint.hasCount() ? dataPoint.getCount() : null;
  }

  private static Double sumOf(DistributionDataPointSnapshot dataPoint) {
    return dataPoint.hasSum() ? dataPoint.getSum() : null;
  }
}
