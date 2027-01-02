/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine;

import com.wxcount.common.json.Jackson;
import com.wxcount.framework.web.RequestSizeLimitFilter;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.service.AgentMetricsStore;
import com.wxcount.kailash.engine.audit.AuditRetentionProperties;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.controller.AgentScopeFilter;
import com.wxcount.kailash.engine.auth.controller.AuthFilter;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.engine.cdprelay.EngineRelayAuthorizer;
import com.wxcount.kailash.engine.config.ObservabilityAuthFilter;
import com.wxcount.kailash.engine.config.SecurityHeadersFilter;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.observability.ForwardingPrometheusScrapeEndpoint;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.slot.RouteReconcileProperties;
import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.facade.Sleeper;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksCatalog;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import jakarta.servlet.DispatcherType;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.Ordered;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.ObjectMapper;

@AutoConfiguration
@EnableScheduling

@SuppressWarnings("PMD.CouplingBetweenObjects")
@ComponentScan("com.wxcount.kailash.engine")
@EnableJpaRepositories({
  "com.wxcount.kailash.engine.slot.repository",
  "com.wxcount.kailash.engine.audit.repository",
  "com.wxcount.kailash.engine.auth.repository",
  "com.wxcount.kailash.engine.agent.repository",
  "com.wxcount.kailash.engine.tenant.repository",
  "com.wxcount.kailash.engine.placement.repository"
})
@EntityScan({
  "com.wxcount.kailash.engine.slot.repository",
  "com.wxcount.kailash.engine.audit.repository",
  "com.wxcount.kailash.engine.auth.repository",
  "com.wxcount.kailash.engine.agent.repository",
  "com.wxcount.kailash.engine.tenant.repository",
  "com.wxcount.kailash.engine.placement.repository"
})
@EnableConfigurationProperties({
  AgentOperationProperties.class,
  AgentMetricsProperties.class,
  SlotTimeoutProperties.class,
  SeedLimitProperties.class,
  SlotWaitProperties.class,
  AuthProperties.class,
  PlacementProperties.class,
  AuditRetentionProperties.class,
  EmbeddedAgentProperties.class,
  RouteReconcileProperties.class,
  SlotStatsProperties.class,
  com.wxcount.kailash.engine.pool.PoolProperties.class
})
public class KailashEngineAutoConfiguration {

  public static final long MAX_REQUEST_BODY_BYTES =
      SeedLimitProperties.HARD_MAX_BYTES
          + SeedLimitProperties.HARD_MAX_SPEC_ENVELOPE_BYTES
          + 1024L * 1024;

  @Bean
  public Sleeper sleeper() {
    return Thread::sleep;
  }

  @Bean(destroyMethod = "shutdown")
  public ExecutorService agentCallExecutor() {
    AtomicInteger threadCounter = new AtomicInteger();
    return new ThreadPoolExecutor(
        4,
        4,
        0L,
        TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(64),
        runnable -> {
          Thread thread = new Thread(runnable, "agent-call-" + threadCounter.getAndIncrement());
          thread.setDaemon(true);
          return thread;
        },
        new ThreadPoolExecutor.AbortPolicy());
  }

  @Bean(destroyMethod = "shutdown")
  public ExecutorService credentialGroupCallExecutor(MeterRegistry meterRegistry) {
    AtomicInteger threadCounter = new AtomicInteger();
    ThreadPoolExecutor executor =
        new ThreadPoolExecutor(
            4,
            4,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(64),
            runnable -> {
              Thread thread =
                  new Thread(runnable, "credential-group-call-" + threadCounter.getAndIncrement());
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
    Gauge.builder(
            "kailash.agent.credential-group.call.queue.depth",
            executor,
            threadPool -> threadPool.getQueue().size())
        .description("凭证组回调执行器当前排队任务数")
        .register(meterRegistry);
    return executor;
  }

  @Bean
  public JsonRpcServer jsonRpcServer(
      Jackson jackson,
      AgentOperationProperties agentProperties,
      @Qualifier("agentCallExecutor") ExecutorService agentCallExecutor) {
    JsonRpcServer server = new JsonRpcServer(jackson, agentProperties.getPingSilence());
    server.setCallExecutor(agentCallExecutor);
    return server;
  }

  @Bean(destroyMethod = "shutdown")
  public ExecutorService agentMetricsPullExecutor() {
    return Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("agent-metrics-pull-", 0).factory());
  }

  @Bean
  public FilterRegistrationBean<AuthFilter> authFilter(
      AuthProvider authProvider, ObjectMapper objectMapper) {
    FilterRegistrationBean<AuthFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new AuthFilter(authProvider, objectMapper));
    registration.addUrlPatterns("/api/*");
    registration.setDispatcherTypes(DispatcherType.REQUEST);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<ObservabilityAuthFilter> observabilityAuthFilter(
      AuthProvider authProvider, ObjectMapper objectMapper) {
    FilterRegistrationBean<ObservabilityAuthFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new ObservabilityAuthFilter(authProvider, objectMapper));
    registration.addUrlPatterns("/actuator/metrics", "/actuator/prometheus");
    registration.setDispatcherTypes(DispatcherType.REQUEST);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<AgentScopeFilter> agentScopeFilter(ObjectMapper objectMapper) {
    FilterRegistrationBean<AgentScopeFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new AgentScopeFilter(objectMapper));
    registration.addUrlPatterns("/api/*");
    registration.setDispatcherTypes(DispatcherType.REQUEST);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<RequestSizeLimitFilter> requestSizeLimitFilter(
      ObjectMapper objectMapper) {
    FilterRegistrationBean<RequestSizeLimitFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new RequestSizeLimitFilter(objectMapper, MAX_REQUEST_BODY_BYTES));
    registration.addUrlPatterns("/api/*");
    registration.setDispatcherTypes(DispatcherType.REQUEST);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 3);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter(
      AuthProperties authProperties) {
    FilterRegistrationBean<SecurityHeadersFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new SecurityHeadersFilter(authProperties));
    registration.addUrlPatterns("/*");
    registration.setDispatcherTypes(DispatcherType.REQUEST);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  @Bean
  public RelayAuthorizer engineRelayAuthorizer(SlotFacade slotFacade) {
    return new EngineRelayAuthorizer(slotFacade);
  }

  @Bean
  public Function<String, CdpRelayHooks> cdpRelayHooksResolver() {
    Map<String, CdpRelayHooks> hooksByCategory = CdpRelayHooksCatalog.loadByCategory();
    return hooksByCategory::get;
  }

  @Bean
  ForwardingPrometheusScrapeEndpoint prometheusEndpoint(
      PrometheusRegistry prometheusRegistry,
      PrometheusConfig prometheusConfig,
      AgentMetricsStore store,
      KailashMetrics metrics,
      AgentMetricsProperties properties) {
    return new ForwardingPrometheusScrapeEndpoint(
        prometheusRegistry,
        prometheusConfig.prometheusProperties(),
        store,
        metrics,
        properties.getStaleAfter());
  }
}
