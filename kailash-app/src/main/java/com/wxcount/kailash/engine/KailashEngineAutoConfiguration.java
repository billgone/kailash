/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine;

import com.wxcount.common.json.Jackson;
import com.wxcount.framework.web.BoundedRequestWrapper;
import com.wxcount.framework.web.RequestSizeLimitFilter;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.audit.AuditRetentionProperties;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.controller.AgentScopeFilter;
import com.wxcount.kailash.engine.auth.controller.AuthFilter;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.engine.cdprelay.EngineRelayAuthorizer;
import com.wxcount.kailash.engine.config.ObservabilityAuthFilter;
import com.wxcount.kailash.engine.config.SecurityHeadersFilter;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.slot.RouteReconcileProperties;
import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.facade.Sleeper;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksCatalog;
import jakarta.servlet.DispatcherType;
import java.util.Map;
import java.util.function.Function;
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
  SlotTimeoutProperties.class,
  SeedLimitProperties.class,
  SlotWaitProperties.class,
  AuthProperties.class,
  PlacementProperties.class,
  AuditRetentionProperties.class,
  EmbeddedAgentProperties.class,
  RouteReconcileProperties.class,
  SlotStatsProperties.class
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

  @Bean
  public JsonRpcServer jsonRpcServer(Jackson jackson, AgentOperationProperties agentProperties) {
    return new JsonRpcServer(jackson, agentProperties.getPingSilence());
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
    registration.setFilter(
        new RequestSizeLimitFilter(
            objectMapper,
            MAX_REQUEST_BODY_BYTES,
            BoundedRequestWrapper.DEFAULT_MAX_PARAMETERS,
            BoundedRequestWrapper.DEFAULT_MAX_PARTS,
            BoundedRequestWrapper.DEFAULT_MAX_FIELD_BYTES));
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
}
