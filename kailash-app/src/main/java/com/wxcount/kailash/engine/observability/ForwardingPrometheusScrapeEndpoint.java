/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.service.AgentMetricsStore;
import io.prometheus.metrics.config.PrometheusPropertiesLoader;
import io.prometheus.metrics.expositionformats.ExpositionFormatWriter;
import io.prometheus.metrics.expositionformats.ExpositionFormats;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshots;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.boot.actuate.endpoint.web.annotation.WebEndpoint;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusOutputFormat;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusScrapeEndpoint;

@Slf4j
@WebEndpoint(id = "prometheus")
public class ForwardingPrometheusScrapeEndpoint extends PrometheusScrapeEndpoint {

  private static final Duration WITHHELD_LOG_INTERVAL = Duration.ofMinutes(5);

  private final AgentMetricsStore store;

  private final KailashMetrics metrics;

  private final Duration staleAfter;

  private final PrometheusRegistry prometheusRegistry;

  private final ExpositionFormats expositionFormats;

  private final LongSupplier wallClockMillis;

  private final ConcurrentMap<String, Long> lastWithheldLogMillis = new ConcurrentHashMap<>();

  public ForwardingPrometheusScrapeEndpoint(
      PrometheusRegistry registry,
      Properties exporterProperties,
      AgentMetricsStore store,
      KailashMetrics metrics,
      Duration staleAfter) {
    this(registry, exporterProperties, store, metrics, staleAfter, System::currentTimeMillis);
  }

  ForwardingPrometheusScrapeEndpoint(
      PrometheusRegistry registry,
      Properties exporterProperties,
      AgentMetricsStore store,
      KailashMetrics metrics,
      Duration staleAfter,
      LongSupplier wallClockMillis) {
    super(registry, exporterProperties);
    this.prometheusRegistry = registry;
    this.store = store;
    this.metrics = metrics;
    this.staleAfter = staleAfter;
    this.expositionFormats =
        ExpositionFormats.init(
            exporterProperties == null
                ? PrometheusPropertiesLoader.load()
                : PrometheusPropertiesLoader.load(exporterProperties));
    this.wallClockMillis = wallClockMillis;
  }

  @Override
  @ReadOperation(producesFrom = PrometheusOutputFormat.class)
  public WebEndpointResponse<byte[]> scrape(
      PrometheusOutputFormat format, @Nullable Set<String> includedNames) {
    MetricSnapshots own =
        includedNames == null
            ? prometheusRegistry.scrape()
            : prometheusRegistry.scrape(includedNames::contains);
    try {
      return new WebEndpointResponse<>(write(format, merge(own, includedNames)), format);
    } catch (Exception exception) {

      log.error("[metrics-endpoint] forwarding failed, serving engine-only metrics", exception);
      metrics.incrementAgentMetricsForwardingErrors();
      try {
        return new WebEndpointResponse<>(write(format, own), format);
      } catch (IOException engineOnlyFailure) {

        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE, "Writing metrics failed", engineOnlyFailure);
      }
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private MetricSnapshots merge(MetricSnapshots own, @Nullable Set<String> includedNames) {
    Map<String, MetricSnapshot> accepted = new HashMap<>();
    List<MetricSnapshot> merged = new ArrayList<>();
    for (MetricSnapshot snapshot : own) {
      merged.add(snapshot);
      accepted.put(prometheusName(snapshot), snapshot);
    }
    for (AgentMetricsStore.ExposedAgent agent : store.exposedAgents(staleAfter)) {
      int withheld = 0;
      for (MetricSnapshot family : agent.families()) {
        String name = prometheusName(family);
        if (includedNames != null && !includedNames.contains(name)) {
          continue;
        }
        MetricSnapshot acceptedSnapshot = accepted.get(name);
        if (acceptedSnapshot != null && conflictsWith(acceptedSnapshot, family)) {
          withheld++;
          warnWithheldOnce(agent.agentId(), name);
          continue;
        }
        merged.add(family);
        if (acceptedSnapshot == null) {
          accepted.put(name, family);
        }
      }
      metrics.setAgentMetricsWithheldFamilies(agent.agentId(), withheld);
    }
    return new MetricSnapshots(merged);
  }

  private static String prometheusName(MetricSnapshot snapshot) {
    return snapshot.getMetadata().getPrometheusName();
  }

  private static boolean conflictsWith(MetricSnapshot accepted, MetricSnapshot candidate) {
    return accepted.getClass() != candidate.getClass()
        || (candidate instanceof HistogramSnapshot candidateHistogram
            && accepted instanceof HistogramSnapshot acceptedHistogram
            && acceptedHistogram.isGaugeHistogram() != candidateHistogram.isGaugeHistogram());
  }

  private void warnWithheldOnce(String agentId, String familyName) {
    String key = agentId + "|" + familyName;
    long now = wallClockMillis.getAsLong();
    AtomicBoolean allowed = new AtomicBoolean();
    lastWithheldLogMillis.compute(
        key,
        (ignored, lastLogged) -> {
          if (lastLogged == null || now - lastLogged >= WITHHELD_LOG_INTERVAL.toMillis()) {
            allowed.set(true);
            return now;
          }
          return lastLogged;
        });
    if (allowed.get()) {
      log.warn(
          "[metrics-endpoint] forwarded family withheld, agentId={}, family={}, reason=type conflict"
              + " with an earlier family of the same name",
          agentId,
          familyName);
    }
  }

  private byte[] write(PrometheusOutputFormat format, MetricSnapshots snapshots)
      throws IOException {
    ExpositionFormatWriter writer =
        switch (format) {
          case CONTENT_TYPE_004 -> expositionFormats.getPrometheusTextFormatWriter();
          case CONTENT_TYPE_OPENMETRICS_100 -> expositionFormats.getOpenMetricsTextFormatWriter();
          case CONTENT_TYPE_PROTOBUF -> expositionFormats.getPrometheusProtobufWriter();
        };
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    writer.write(out, snapshots);
    return out.toByteArray();
  }
}
