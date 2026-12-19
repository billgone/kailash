/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.kailash.engine.agent.service.AgentMetricsStore;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.ClassicHistogramBuckets;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.Exemplars;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusOutputFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ForwardingPrometheusScrapeEndpointTest {

  private static final Duration STALE_AFTER = Duration.ofSeconds(30);

  private static final String AGENT_A = "agent-a";

  private static final String AGENT_B = "agent-b";

  private PrometheusRegistry engineRegistry;
  private AgentMetricsStore store;
  private KailashMetrics metrics;
  private SimpleMeterRegistry meterRegistry;

  private AtomicLong wallMillis;

  @BeforeEach
  void setUp() {
    engineRegistry = new PrometheusRegistry();
    store = new AgentMetricsStore();
    meterRegistry = new SimpleMeterRegistry();
    metrics = new KailashMetrics(meterRegistry, mock(CategoryService.class));
    wallMillis = new AtomicLong(1_000_000L);
  }

  @Test
  void forwardsAgentFamiliesWithTheirLabels() {
    engineGauge("engine_heap", 1.0);
    exposeAgent(store, AGENT_A, counter("agent_ops", 3.0, AGENT_A));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004);

    assertThat(count(text, "agent_ops_total{kailash_source=\"agent-a\"} 3.0")).isEqualTo(1);
    assertThat(text).contains("# TYPE agent_ops_total counter");
  }

  @Test
  void sameNameSameTypeIsMergedIntoOneFamily() {
    engineGauge("x_bytes", 1.0);
    exposeAgent(store, AGENT_A, gauge("x_bytes", 2.0, AGENT_A));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004);

    assertThat(count(text, "# TYPE x_bytes gauge")).isEqualTo(1);
    assertThat(text).contains("x_bytes{kailash_source=\"engine\"} 1.0");
    assertThat(text).contains("x_bytes{kailash_source=\"agent-a\"} 2.0");
  }

  @Test
  void typeConflictWithEngineFamilyIsWithheld() {
    engineGauge("y_seconds", 1.0);
    exposeAgent(store, AGENT_A, counter("y_seconds", 2.0, AGENT_A));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004);

    assertThat(text).contains("y_seconds{kailash_source=\"engine\"} 1.0");
    assertThat(text).doesNotContain("kailash_source=\"agent-a\"");
    assertThat(withheldGauge(AGENT_A)).isEqualTo(1.0);
  }

  @Test
  void typeConflictBetweenTwoAgentsWithholdsTheLaterOne() {
    exposeAgent(store, AGENT_A, counter("w_seconds", 1.0, AGENT_A));
    exposeAgent(store, AGENT_B, gauge("w_seconds", 2.0, AGENT_B));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004);

    assertThat(text).contains("w_seconds_total{kailash_source=\"agent-a\"} 1.0");
    assertThat(text).doesNotContain("kailash_source=\"agent-b\"");
    assertThat(withheldGauge(AGENT_A)).isEqualTo(0.0);
    assertThat(withheldGauge(AGENT_B)).isEqualTo(1.0);
  }

  @Test
  void gaugeAndClassicHistogramConflictIsWithheld() {
    exposeAgent(store, AGENT_A, classicHistogram("h_seconds", AGENT_A));
    exposeAgent(store, AGENT_B, gaugeHistogram("h_seconds", AGENT_B));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004);

    assertThat(text).contains("kailash_source=\"agent-a\"");
    assertThat(text).doesNotContain("kailash_source=\"agent-b\"");
    assertThat(withheldGauge(AGENT_A)).isEqualTo(0.0);
    assertThat(withheldGauge(AGENT_B)).isEqualTo(1.0);
  }

  @Test
  void conflictLogIsRateLimited() {
    engineGauge("c_one", 1.0);
    engineGauge("c_two", 2.0);
    exposeAgent(store, AGENT_A, counter("c_one", 9.0, AGENT_A));
    ForwardingPrometheusScrapeEndpoint endpoint = endpoint();
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004);
      wallMillis.addAndGet(Duration.ofMinutes(1).toMillis());
      text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004);
      wallMillis.addAndGet(Duration.ofMinutes(1).toMillis());
      text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004);

      assertThat(warnLines(appender)).hasSize(1);

      exposeAgent(store, AGENT_A, counter("c_one", 9.0, AGENT_A), counter("c_two", 8.0, AGENT_A));
      text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004);

      assertThat(warnLines(appender)).hasSize(2);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void staleOrDisconnectedAgentsAreNotExposed() {
    engineGauge("engine_heap", 1.0);
    ScriptedStore scriptedStore = new ScriptedStore();
    exposeAgent(scriptedStore, AGENT_A, gauge("stale_family", 7.0, AGENT_A));
    ForwardingPrometheusScrapeEndpoint endpoint = endpoint(scriptedStore);

    scriptedStore.exposed = List.of();
    assertThat(text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004))
        .doesNotContain("kailash_source=\"agent-a\"");
    assertThat(scriptedStore.lastStaleAfter).isEqualTo(STALE_AFTER);

    scriptedStore.exposed = null;
    assertThat(text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004))
        .contains("kailash_source=\"agent-a\"");

    scriptedStore.markDisconnected(AGENT_A);
    assertThat(text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004))
        .doesNotContain("kailash_source=\"agent-a\"");
  }

  @Test
  void includedNamesAppliesToBothSides() {
    engineGauge("x_bytes", 1.0);
    engineGauge("other_engine", 5.0);
    exposeAgent(store, AGENT_A, gauge("x_bytes", 2.0, AGENT_A), gauge("other_agent", 6.0, AGENT_A));

    String text = text(endpoint(), PrometheusOutputFormat.CONTENT_TYPE_004, Set.of("x_bytes"));

    assertThat(text).contains("x_bytes{kailash_source=\"engine\"} 1.0");
    assertThat(text).contains("x_bytes{kailash_source=\"agent-a\"} 2.0");
    assertThat(text).doesNotContain("other_engine");
    assertThat(text).doesNotContain("other_agent");
  }

  @Test
  void allThreeFormatsProduceOutput() {
    engineGauge("engine_heap", 1.0);
    exposeAgent(store, AGENT_A, gauge("agent_gauge", 2.0, AGENT_A));
    ForwardingPrometheusScrapeEndpoint endpoint = endpoint();

    for (PrometheusOutputFormat format : PrometheusOutputFormat.values()) {
      WebEndpointResponse<byte[]> response = endpoint.scrape(format, null);
      assertThat(response.getStatus()).as("format %s should respond 200", format).isEqualTo(200);
      assertThat(response.getBody()).as("format %s should have a body", format).isNotEmpty();
    }
  }

  @Test
  void forwardingFailureFallsBackToEngineOnly() {
    engineGauge("engine_heap", 1.0);
    ScriptedStore failingStore = new ScriptedStore();
    exposeAgent(failingStore, AGENT_A, gauge("agent_gauge", 2.0, AGENT_A));
    failingStore.toThrow = new RuntimeException("store exploded");

    WebEndpointResponse<byte[]> response =
        endpoint(failingStore).scrape(PrometheusOutputFormat.CONTENT_TYPE_004, null);

    assertThat(response.getStatus()).isEqualTo(200);
    String text = new String(response.getBody(), StandardCharsets.UTF_8);
    assertThat(text).contains("engine_heap{kailash_source=\"engine\"} 1.0");
    assertThat(text).doesNotContain("kailash_source=\"agent-a\"");
    assertThat(meterRegistry.get("kailash.agent.metrics.forwarding.errors").counter().count())
        .isEqualTo(1.0);
  }

  private void engineGauge(String name, double value) {
    engineRegistry.register(
        () ->
            new GaugeSnapshot(
                new MetricMetadata(name, "engine test gauge"),
                List.of(
                    new GaugeSnapshot.GaugeDataPointSnapshot(
                        value, Labels.of("kailash_source", "engine"), null))));
  }

  private void exposeAgent(AgentMetricsStore target, String agentId, MetricSnapshot... families) {
    target.register(agentId);
    metrics.registerAgentMetrics(agentId);
    target.recordSuccess(agentId, List.of(families));
  }

  private static MetricSnapshot counter(String name, double value, String source) {
    return new CounterSnapshot(
        new MetricMetadata(name, "test counter"),
        List.of(
            new CounterSnapshot.CounterDataPointSnapshot(
                value, Labels.of("kailash_source", source), null, 0L)));
  }

  private static MetricSnapshot gauge(String name, double value, String source) {
    return new GaugeSnapshot(
        new MetricMetadata(name, "test gauge"),
        List.of(
            new GaugeSnapshot.GaugeDataPointSnapshot(
                value, Labels.of("kailash_source", source), null)));
  }

  private static MetricSnapshot classicHistogram(String name, String source) {
    return new HistogramSnapshot(
        new MetricMetadata(name, "test classic histogram"),
        List.of(
            new HistogramSnapshot.HistogramDataPointSnapshot(
                ClassicHistogramBuckets.of(new double[] {Double.POSITIVE_INFINITY}, new long[] {3}),
                1.5,
                Labels.of("kailash_source", source),
                Exemplars.EMPTY,
                0L)));
  }

  private static MetricSnapshot gaugeHistogram(String name, String source) {
    return new HistogramSnapshot(
        true,
        new MetricMetadata(name, "test gauge histogram"),
        List.of(
            new HistogramSnapshot.HistogramDataPointSnapshot(
                ClassicHistogramBuckets.of(new double[] {Double.POSITIVE_INFINITY}, new long[] {3}),
                1.5,
                Labels.of("kailash_source", source),
                Exemplars.EMPTY,
                0L)));
  }

  private ForwardingPrometheusScrapeEndpoint endpoint(AgentMetricsStore target) {
    LongSupplier clock = wallMillis::get;
    return new ForwardingPrometheusScrapeEndpoint(
        engineRegistry, new Properties(), target, metrics, STALE_AFTER, clock);
  }

  private ForwardingPrometheusScrapeEndpoint endpoint() {
    return endpoint(store);
  }

  @org.junit.jupiter.api.Test
  void nullExporterPropertiesFallsBackToLoadedDefaults() {
    engineGauge("kailash_slots_active", 3.0);
    ForwardingPrometheusScrapeEndpoint endpoint =
        new ForwardingPrometheusScrapeEndpoint(
            engineRegistry, null, store, metrics, STALE_AFTER, wallMillis::get);

    String body = text(endpoint, PrometheusOutputFormat.CONTENT_TYPE_004, null);

    assertThat(body)
        .as("缺省腿写出的应是 engine 自身族的完整样本行，不只是 kailash_ 前缀擦边命中")
        .contains("kailash_slots_active{kailash_source=\"engine\"} 3.0");
  }

  private static String text(
      ForwardingPrometheusScrapeEndpoint endpoint,
      PrometheusOutputFormat format,
      Set<String> includedNames) {
    byte[] body = endpoint.scrape(format, includedNames).getBody();
    return new String(body, StandardCharsets.UTF_8);
  }

  private static String text(
      ForwardingPrometheusScrapeEndpoint endpoint, PrometheusOutputFormat format) {
    return text(endpoint, format, null);
  }

  private double withheldGauge(String agentId) {
    Gauge gauge =
        meterRegistry
            .find("kailash.agent.metrics.withheld.families")
            .tags("kailash_source", agentId)
            .gauge();
    return gauge == null ? Double.NaN : gauge.value();
  }

  private static ListAppender<ILoggingEvent> attachAppender() {
    Logger logger = (Logger) LoggerFactory.getLogger(ForwardingPrometheusScrapeEndpoint.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    return appender;
  }

  private static void detachAppender(ListAppender<ILoggingEvent> appender) {
    ((Logger) LoggerFactory.getLogger(ForwardingPrometheusScrapeEndpoint.class))
        .detachAppender(appender);
    appender.stop();
  }

  private static List<String> warnLines(ListAppender<ILoggingEvent> appender) {
    return appender.list.stream()
        .filter(event -> event.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .filter(message -> message.contains("[metrics-endpoint]"))
        .toList();
  }

  private static int count(String haystack, String needle) {
    int index = 0;
    int occurrences = 0;
    while ((index = haystack.indexOf(needle, index)) >= 0) {
      occurrences++;
      index += needle.length();
    }
    return occurrences;
  }

  private static final class ScriptedStore extends AgentMetricsStore {

    private List<ExposedAgent> exposed;

    private Duration lastStaleAfter;

    private RuntimeException toThrow;

    @Override
    public List<ExposedAgent> exposedAgents(Duration staleAfter) {
      this.lastStaleAfter = staleAfter;
      if (toThrow != null) {
        throw toThrow;
      }
      return exposed != null ? exposed : super.exposedAgents(staleAfter);
    }
  }
}
