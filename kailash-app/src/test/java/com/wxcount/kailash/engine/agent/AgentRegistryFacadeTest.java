/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.service.AgentRegistryService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.facade.PoolFacade;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRegistryFacadeTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  private final AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
  private final InstanceService instanceService = mock(InstanceService.class);
  private final UserManagementService userManagementService = mock(UserManagementService.class);
  private final AuditService auditService = mock(AuditService.class);

  private Logger facadeLogger;

  private ListAppender<ILoggingEvent> facadeLogEvents;
  private Level facadeLoggerOriginalLevel;

  @BeforeEach
  void captureFacadeLogs() {
    facadeLogger = (Logger) LoggerFactory.getLogger(AgentRegistryFacade.class);
    facadeLoggerOriginalLevel = facadeLogger.getLevel();
    facadeLogger.setLevel(Level.DEBUG);
    facadeLogEvents = new ListAppender<>();
    facadeLogEvents.start();
    facadeLogger.addAppender(facadeLogEvents);
  }

  @AfterEach
  void releaseFacadeLogs() {
    facadeLogger.detachAppender(facadeLogEvents);
    facadeLogger.setLevel(facadeLoggerOriginalLevel);
  }

  private AgentRegistryFacade facade() {
    return facade(new AgentOperationProperties());
  }

  private AgentRegistryFacade facade(AgentOperationProperties properties) {

    when(instanceService.updateAgentInstanceHealthGuarded(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenReturn(1);
    when(instanceService.updateAgentInstanceHealthRecovered(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenReturn(1);

    when(instanceService.markAgentInstanceDown(
            anyString(), anyString(), anyString(), any(Instant.class), anyString()))
        .thenReturn(1);

    when(instanceService.persistAgentInstance(
            anyString(),
            anyString(),
            any(),
            anyString(),
            any(),
            any(),
            any(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(new InstanceService.RegisteredInstanceHealth(true, null, false));
    java.util.concurrent.atomic.AtomicReference<AgentRegistryFacade> holder =
        new java.util.concurrent.atomic.AtomicReference<>();
    org.springframework.beans.factory.ObjectFactory<AgentRegistryFacade> self = holder::get;

    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            properties,
            new com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties(),
            auditService,
            mock(PoolFacade.class),
            self,
            ProductVersion.parse("1.2.3"));
    holder.set(facade);

    return facade;
  }

  private static UserEntity agentAccount(String username, String pool, String tenantId) {
    UserEntity user = new UserEntity();
    user.setUsername(username);
    user.setRole(UserRole.AGENT);
    user.setAgentPool(pool);
    user.setTenantId(tenantId);
    return user;
  }

  @Test
  void heartbeat_rejectsUnregisteredInstance() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "ghost-1")).thenReturn(Optional.empty());

    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "ghost-1", "postgresql", true, null, null, null)));

    assertThatThrownBy(() -> facade.heartbeatInTransaction("agent-a", request.instances()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("register it first");
  }

  @Test
  void heartbeat_rejectsForeignOwnership() {
    AgentRegistryFacade facade = facade();
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory("postgresql");
    instance.setName("pg-1");
    instance.setAgentId("agent-b");
    when(instanceService.findInstance("postgresql", "pg-1")).thenReturn(Optional.of(instance));

    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "pg-1", "postgresql", true, null, null, null)));

    assertThatThrownBy(() -> facade.heartbeatInTransaction("agent-a", request.instances()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("does not belong to agent agent-a");
  }

  @Test
  void heartbeat_strikeBelowThresholdKeepsInstanceInPlacement() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 1)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthRecovered(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(2),
            eq(true),
            eq(1));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] probe strike 2/3 (still in placement)")
                  .contains("instance=postgresql/pg-1");
            });

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void heartbeat_strikeAtThresholdFlipsUnhealthyWithWarn() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(3),
            eq(true),
            eq(2));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] instance marked unhealthy by heartbeat")
                  .contains("category=postgresql")
                  .contains("name=pg-1")
                  .contains("probeFailures=3 (threshold 3)")
                  .contains("agent report: healthy=false");
            });
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
    assertThat(captor.getValue().outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
    assertThat(captor.getValue().operator()).isEqualTo("agent-a");
    assertThat(captor.getValue().triggerSource()).isEqualTo(TriggerSource.API);
    assertThat(captor.getValue().category()).isEqualTo("postgresql");
    assertThat(captor.getValue().resourceName()).isEqualTo("pg-1");
    assertThat(captor.getValue().detailJson())
        .contains("\"name\":\"pg-1\"")
        .contains("\"agentId\":\"agent-a\"")
        .contains("\"healthy\":false")
        .contains("\"wasHealthy\":true")
        .contains("\"probeFailures\":3")
        .contains("\"threshold\":3")
        .contains("agent report: healthy=false");
  }

  @Test
  void heartbeat_healthyReportFlipsBackImmediatelyAndZeroesStrikes() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(false, 7)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", true).instances());

    verify(instanceService)
        .updateAgentInstanceHealthRecovered(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(0),
            eq(false),
            eq(7));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] instance marked healthy by heartbeat")
                  .contains("probeFailures cleared (was 7)");
            });
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
    assertThat(captor.getValue().operator()).isEqualTo("agent-a");
    assertThat(captor.getValue().detailJson())
        .contains("\"healthy\":true")
        .contains("\"wasHealthy\":false")
        .contains("\"probeFailures\":0")
        .contains("\"threshold\":3");
  }

  @Test
  void heartbeat_healthyReportIncludesDiscoveredContextCountInAuditDetail() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(false, 0)));
    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "pg-1", "postgresql", true, Set.of("ctx-a", "ctx-b"), null, null)));

    facade.heartbeatInTransaction("agent-a", request.instances());

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
    assertThat(captor.getValue().detailJson()).contains("agent report: healthy=true, contexts=2");
  }

  @Test
  void heartbeat_alreadyDownStaysSilentAndKeepsCounting() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(false, 3)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(4),
            eq(false),
            eq(3));
    assertThat(facadeLogEvents.list)
        .as("状态未翻转 + 已 DOWN——既不打 WARN 也不打 strike INFO")
        .noneMatch(
            event ->
                event.getLevel() == Level.WARN
                    || (event.getLevel() == Level.INFO
                        && event.getFormattedMessage().contains("[agent-registry]")));

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void heartbeat_thresholdOneFlipsOnFirstStrike() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatUnhealthyStrikes(1);
    AgentRegistryFacade facade = facade(properties);
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 0)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(1),
            eq(true),
            eq(0));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("probeFailures=1 (threshold 1)");
            });
  }

  @Test
  void heartbeat_dropsBeatWhenConcurrentFlipSupersedesReadState() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    when(instanceService.updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            anyInt(),
            eq(true),
            eq(2)))
        .thenReturn(0);

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(3),
            eq(true),
            eq(2));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] heartbeat superseded by concurrent state change")
                  .contains("instance=postgresql/pg-1")
                  .contains("readState=(healthy=true, probeFailures=2)");
            })
        .noneMatch(
            event ->
                event.getFormattedMessage().contains("probe strike")
                    || event.getFormattedMessage().contains("marked unhealthy by heartbeat")
                    || event.getFormattedMessage().contains("marked healthy by heartbeat"));

    verify(instanceService, never())
        .reconcileHeartbeatContexts(
            anyString(),
            anyString(),
            any());
    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void heartbeat_writesInstancesInNameAscendingOrderRegardlessOfReportOrder() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-c"))
        .thenReturn(Optional.of(instanceRowNamed("pg-c", true, 0)));
    when(instanceService.findInstance("postgresql", "pg-a"))
        .thenReturn(Optional.of(instanceRowNamed("pg-a", true, 0)));

    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "pg-c", "postgresql", true, null, null, null),
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "pg-a", "postgresql", true, null, null, null)));

    facade.heartbeatInTransaction("agent-a", request.instances());

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(instanceService);
    order
        .verify(instanceService)
        .updateAgentInstanceHealthRecovered(
            eq("postgresql"),
            eq("pg-a"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(0),
            eq(true),
            eq(0));
    order
        .verify(instanceService)
        .updateAgentInstanceHealthRecovered(
            eq("postgresql"),
            eq("pg-c"),
            eq("agent-a"),
            any(Instant.class),
            anyString(),
            eq(0),
            eq(true),
            eq(0));
  }

  @Test
  void heartbeat_persistsGaugesEvenWhenGuardMisses() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 1)));

    when(instanceService.updateAgentInstanceHealthRecovered(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenReturn(0);

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", false, Map.of("connections", 42L)).instances());

    verify(instanceService)
        .updateAgentInstanceGauges(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), eq(Map.of("connections", 42L)));

    verify(instanceService, never())
        .reconcileHeartbeatContexts(
            anyString(),
            anyString(),
            any());

    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] heartbeat superseded by concurrent state change");
            });
  }

  @Test
  void heartbeat_forwardsGaugesOnAppliedBeat() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 0)));

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", true, Map.of("connections", 7L)).instances());

    verify(instanceService)
        .updateAgentInstanceGauges(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), eq(Map.of("connections", 7L)));
  }

  @Test
  void heartbeat_forwardsProbeDetailToGuardedWrite() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction(
        "agent-a",
        heartbeatRequest("pg-1", false, null, "SELECT 1 failed: Connection refused").instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            eq("agent report: SELECT 1 failed: Connection refused"),
            eq(3),
            eq(true),
            eq(2));
  }

  @Test
  void heartbeat_nullDetailFallsBackToBooleanEcho() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            eq("agent report: healthy=false"),
            eq(3),
            eq(true),
            eq(2));
  }

  @Test
  void heartbeat_truncatesOversizedDetailToColumnWidth() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    String oversized = "x".repeat(300);

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", false, null, oversized).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            argThat(
                detail ->
                    detail.length() == 256
                        && detail.startsWith("agent report: x")
                        && detail.endsWith("...")),
            eq(3),
            eq(true),
            eq(2));
  }

  private static InstanceEntity instanceRow(boolean healthy, int probeFailures) {
    return instanceRowNamed("pg-1", healthy, probeFailures);
  }

  private static InstanceEntity instanceRowNamed(String name, boolean healthy, int probeFailures) {
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory("postgresql");
    instance.setName(name);
    instance.setAgentId("agent-a");
    instance.setHealthy(healthy);
    instance.setProbeFailures(probeFailures);
    return instance;
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(String name, boolean healthy) {
    return heartbeatRequest(name, healthy, null);
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(
      String name, boolean healthy, Map<String, Long> gauges) {
    return heartbeatRequest(name, healthy, gauges, null);
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(
      String name, boolean healthy, Map<String, Long> gauges, String detail) {
    return new AgentMessages.HeartbeatRequest(
        List.of(
            new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                name, "postgresql", healthy, null, gauges, detail)));
  }

  @Test
  void isAgentIdentityValid_agentAndRootAccountsPass() {
    AgentRegistryFacade facade = facade();
    UserEntity agent = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.findAccount("agent-a")).thenReturn(Optional.of(agent));
    UserEntity root = new UserEntity();
    root.setUsername("root");
    root.setRole(com.wxcount.kailash.sdk.auth.UserRole.ROOT);
    when(userManagementService.findAccount("root")).thenReturn(Optional.of(root));

    assertThat(facade.isAgentIdentityValid(principalOf("agent-a", UserRole.AGENT))).isTrue();
    assertThat(facade.isAgentIdentityValid(principalOf("root", UserRole.ROOT))).isTrue();
  }

  @Test
  void isAgentIdentityValid_deletedOrDemotedAccountFails() {
    AgentRegistryFacade facade = facade();
    when(userManagementService.findAccount("ghost")).thenReturn(Optional.empty());
    UserEntity demoted = agentAccount("agent-b", "PROVIDER", null);
    demoted.setRole(UserRole.USER);
    when(userManagementService.findAccount("agent-b")).thenReturn(Optional.of(demoted));

    assertThat(facade.isAgentIdentityValid(principalOf("ghost", UserRole.AGENT))).isFalse();
    assertThat(facade.isAgentIdentityValid(principalOf("agent-b", UserRole.AGENT))).isFalse();
  }

  @Test
  void isAgentIdentityValid_roleDriftWithinAdmittedSetPasses() {
    AgentRegistryFacade facade = facade();
    UserEntity nowRoot = agentAccount("agent-c", "PROVIDER", null);
    nowRoot.setRole(UserRole.ROOT);
    when(userManagementService.findAccount("agent-c")).thenReturn(Optional.of(nowRoot));

    assertThat(facade.isAgentIdentityValid(principalOf("agent-c", UserRole.AGENT))).isTrue();
  }

  private static com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser principalOf(
      String username, UserRole role) {
    return new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser("u", username, role, null);
  }

  @Test
  void applyAgentDownIfStillDisconnected_decidesUnderAgentRowLockAndSkipsWhenSuccessorTookOver() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(2));
    List<String> callOrder = new java.util.ArrayList<>();
    when(agentRegistryService.findAgentForUpdate("agent-a"))
        .thenAnswer(
            invocation -> {
              callOrder.add("lock");
              return Optional.of(agent);
            });

    facade.applyAgentDownIfStillDisconnected(
        "agent-a",
        "register committed after disconnect",
        () -> {
          callOrder.add("decide");
          return false;
        });

    assertThat(callOrder).containsExactly("lock", "decide");

    verify(instanceService, never())
        .listAgentInstances(
            anyString());

    verify(instanceService, never())
        .findInstanceForUpdate(
            anyString(),
            anyString());

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void applyAgentDownIfStillDisconnected_flipsWhenStillDisconnected() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(2));
    when(agentRegistryService.findAgentForUpdate("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity healthy = new InstanceEntity();
    healthy.setCategory("postgresql");
    healthy.setName("pg-1");
    healthy.setAgentId("agent-a");
    healthy.setHealthy(true);
    healthy.setDownSince(null);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(healthy));
    when(instanceService.findInstanceForUpdate("postgresql", "pg-1"))
        .thenReturn(Optional.of(healthy));
    when(instanceService.markAgentInstanceDown(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), any(Instant.class), anyString()))
        .thenReturn(1);

    facade.applyAgentDownIfStillDisconnected(
        "agent-a", "register committed after disconnect", () -> true);

    verify(instanceService)
        .markAgentInstanceDown(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), any(Instant.class), anyString());
    verify(auditService, atLeastOnce()).record(any());
  }

  @Test
  void applyAgentDown_doesNotTakeAgentRowLock() {
    AgentRegistryFacade facade = facade();
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.empty());

    facade.applyAgentDown("agent-a", "ws closed: 1000");

    verify(agentRegistryService, never()).findAgentForUpdate(anyString());
  }

  @Test
  void applyAgentDown_noopForUnknownAgent() {
    AgentRegistryFacade facade = facade();
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.empty());

    facade.applyAgentDown("agent-a", "ws closed: 1000");

    verify(instanceService, never())
        .listAgentInstances(
            anyString());

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void applyAgentDown_noopWhenInstanceAlreadyInDownEpisode() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(120));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity inEpisode = new InstanceEntity();
    inEpisode.setCategory("postgresql");
    inEpisode.setName("pg-1");
    inEpisode.setAgentId("agent-a");
    inEpisode.setHealthy(false);
    inEpisode.setDownSince(Instant.now().minusSeconds(60));
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(inEpisode));
    when(instanceService.findInstanceForUpdate("postgresql", "pg-1"))
        .thenReturn(Optional.of(inEpisode));

    facade.applyAgentDown("agent-a", "ws closed: 1001");

    verify(instanceService).findInstanceForUpdate("postgresql", "pg-1");

    verify(instanceService, never())
        .markAgentInstanceDown(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString());

    verify(instanceService, never())
        .markAgentInstanceDownStaleDetail(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString());

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void applyAgentDown_skipsInstanceVanishedBeforeLock() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity ghost = new InstanceEntity();
    ghost.setCategory("postgresql");
    ghost.setName("pg-ghost");
    ghost.setAgentId("agent-a");
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(ghost));
    when(instanceService.findInstanceForUpdate("postgresql", "pg-ghost"))
        .thenReturn(Optional.empty());

    facade.applyAgentDown("agent-a", "ws closed: 1008");

    verify(instanceService).findInstanceForUpdate("postgresql", "pg-ghost");

    verify(instanceService, never())
        .markAgentInstanceDown(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString());

    verify(instanceService, never())
        .markAgentInstanceDownStaleDetail(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString());

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void applyAgentDown_processesInstancesInNameAscendingOrder() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity c = new InstanceEntity();
    c.setCategory("postgresql");
    c.setName("pg-c");
    c.setAgentId("agent-a");
    InstanceEntity a = new InstanceEntity();
    a.setCategory("postgresql");
    a.setName("pg-a");
    a.setAgentId("agent-a");

    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(c, a));
    when(instanceService.findInstanceForUpdate("postgresql", "pg-c")).thenReturn(Optional.of(c));
    when(instanceService.findInstanceForUpdate("postgresql", "pg-a")).thenReturn(Optional.of(a));

    facade.applyAgentDown("agent-a", "ws closed: 1006");

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(instanceService);
    order
        .verify(instanceService)
        .markAgentInstanceDown(
            eq("postgresql"), eq("pg-a"), eq("agent-a"), any(Instant.class), anyString());
    order
        .verify(instanceService)
        .markAgentInstanceDown(
            eq("postgresql"), eq("pg-c"), eq("agent-a"), any(Instant.class), anyString());
  }

  @Test
  void applyAgentDown_writesZeroProbeFailures() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity up = new InstanceEntity();
    up.setCategory("postgresql");
    up.setName("pg-1");
    up.setAgentId("agent-a");
    up.setHealthy(true);
    up.setProbeFailures(2);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(up));

    when(instanceService.findInstanceForUpdate("postgresql", "pg-1")).thenReturn(Optional.of(up));

    facade.applyAgentDown("agent-a", "ws closed: 1006");

    verify(instanceService)
        .markAgentInstanceDown(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            argThat(detail -> detail.contains("agent down") && detail.contains("1006")));

    verify(instanceService, never())
        .markAgentInstanceDownStaleDetail(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            anyString());

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, org.mockito.Mockito.times(2)).record(captor.capture());
    assertThat(captor.getAllValues())
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
              assertThat(record.outcome()).isEqualTo(AuditEventRecord.OUTCOME_SUCCESS);
              assertThat(record.operator()).isEqualTo("system");
              assertThat(record.triggerSource()).isEqualTo(TriggerSource.API);
              assertThat(record.category()).isEqualTo("postgresql");
              assertThat(record.resourceName()).isEqualTo("pg-1");
              assertThat(record.detailJson())
                  .contains("\"healthy\":false")
                  .contains("\"wasHealthy\":true")
                  .contains("\"probeFailures\":0")
                  .contains("\"reason\":\"ws closed: 1006\"")
                  .contains("\"lastHeartbeatAt\":")
                  .contains("agent down");
            })
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_DOWN);
              assertThat(record.operator()).isEqualTo("system");
            });
  }

  @Test
  void
      applyAgentDown_recordsAgentDownWithoutSecondHealthFlipWhenStaleDetailMarksAlreadyUnhealthy() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity alreadyDownByHeartbeat = new InstanceEntity();
    alreadyDownByHeartbeat.setCategory("postgresql");
    alreadyDownByHeartbeat.setName("pg-1");
    alreadyDownByHeartbeat.setAgentId("agent-a");
    alreadyDownByHeartbeat.setHealthy(false);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(alreadyDownByHeartbeat));

    when(instanceService.findInstanceForUpdate("postgresql", "pg-1"))
        .thenReturn(Optional.of(alreadyDownByHeartbeat));
    when(instanceService.markAgentInstanceDown(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), any(Instant.class), anyString()))
        .thenReturn(0);
    when(instanceService.markAgentInstanceDownStaleDetail(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            any(Instant.class),
            argThat(detail -> detail.contains("agent down") && detail.contains("1006"))))
        .thenReturn(1);

    facade.applyAgentDown("agent-a", "ws closed: 1006");

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.AGENT_DOWN);
    assertThat(captor.getValue().operator()).isEqualTo("system");
    assertThat(captor.getValue().detailJson()).contains("postgresql/pg-1");
  }

  @Test
  void applyAgentDown_skipsAuditWhenBothConditionalUpdatesMiss() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity up = new InstanceEntity();
    up.setCategory("postgresql");
    up.setName("pg-1");
    up.setAgentId("agent-a");
    up.setHealthy(true);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(up));

    when(instanceService.findInstanceForUpdate("postgresql", "pg-1")).thenReturn(Optional.of(up));
    when(instanceService.markAgentInstanceDown(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), any(Instant.class), anyString()))
        .thenReturn(0);
    when(instanceService.markAgentInstanceDownStaleDetail(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), any(Instant.class), anyString()))
        .thenReturn(0);

    facade.applyAgentDown("agent-a", "ws closed: 1007");

    verify(auditService, never())
        .record(
            any());

  }

  @Test
  void register_afterDownAuditsAgentRecovery() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    InstanceEntity restored = new InstanceEntity();
    restored.setCategory("postgresql");
    restored.setName("pg-1");
    restored.setAgentId("agent-a");
    restored.setHealthy(true);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(restored));

    when(instanceService.persistAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            isNull(),
            eq("pg:5432"),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(new InstanceService.RegisteredInstanceHealth(true, null, true));

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "0.0.1",
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", null, "pg:5432", null, 10, null, null, null)));

    facade.register(
        new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
            "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
        request);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, org.mockito.Mockito.times(2)).record(captor.capture());
    assertThat(captor.getAllValues())
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.INSTANCE_REGISTER);
            })
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_UP);
              assertThat(record.operator()).isEqualTo("agent-a");
              assertThat(record.resourceName()).isEqualTo("agent-a");
              assertThat(record.detailJson())
                  .contains("\"instancesMarkedUp\":[\"postgresql/pg-1\"]");
            });
  }

  @Test
  void register_withoutDownEpisode_doesNotAuditAgentUp() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of());

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "0.0.1",
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", null, "pg:5432", null, 10, null, null, null)));

    facade.register(
        new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
            "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
        request);

    verify(auditService, never())
        .record(
            argThat(
                record ->
                    record != null
                        && AuditEventType.AGENT_UP.equals(
                            record.eventType())));

    verify(auditService, org.mockito.Mockito.times(1)).record(any(AuditEventRecord.class));
  }

  @Test
  void register_afterDownAlsoAuditsInstanceLevelRecovery() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    InstanceEntity restored = new InstanceEntity();
    restored.setCategory("postgresql");
    restored.setName("pg-1");
    restored.setAgentId("agent-a");
    restored.setHealthy(true);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(restored));

    when(instanceService.persistAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            isNull(),
            eq("pg:5432"),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(new InstanceService.RegisteredInstanceHealth(false, "agent-a", true));

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "0.0.1",
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", null, "pg:5432", null, 10, null, null, null)));

    facade.register(
        new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
            "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
        request);

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, org.mockito.Mockito.times(3)).record(captor.capture());
    assertThat(captor.getAllValues())
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.INSTANCE_REGISTER);
            })
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
              assertThat(record.operator()).isEqualTo("agent-a");
              assertThat(record.category()).isEqualTo("postgresql");
              assertThat(record.resourceName()).isEqualTo("pg-1");
              assertThat(record.detailJson())
                  .contains("\"agentId\":\"agent-a\"")
                  .contains("\"previousAgentId\":\"agent-a\"")
                  .contains("\"healthy\":true")
                  .contains("\"wasHealthy\":false")
                  .contains("\"probeFailures\":0")
                  .contains("agent register");
            })
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_UP);
            });
  }

  @Test
  void register_crossAgentTakeoverUnhealthyAuditsWithPreviousAgentId() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.persistAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            isNull(),
            eq("pg-pg-1:5432"),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(new InstanceService.RegisteredInstanceHealth(false, "agent-old", false));

    facade.register(agentPrincipal(), requestOf(spec("pg-1")));

    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, org.mockito.Mockito.times(2)).record(captor.capture());
    assertThat(captor.getAllValues())
        .anySatisfy(
            record -> {
              assertThat(record.eventType()).isEqualTo(AuditEventType.INSTANCE_HEALTH_CHANGE);
              assertThat(record.operator()).isEqualTo("agent-a");
              assertThat(record.detailJson())
                  .contains("\"agentId\":\"agent-a\"")
                  .contains("\"previousAgentId\":\"agent-old\"")
                  .contains("\"healthy\":true")
                  .contains("\"wasHealthy\":false");
            });
  }

  @Test
  void register_locksDeclaredAndUnreportedInUnifiedNameAscendingOrder() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.listAgentInstances("agent-a"))
        .thenReturn(List.of(agentRow("pg-b"), agentRow("pg-a")));

    facade.register(agentPrincipal(), requestOf(spec("pg-c"), spec("pg-a")));

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(instanceService);
    order
        .verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-a"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
    order.verify(instanceService).retireUnreportedInstance("postgresql", "pg-b", "agent-a");
    order
        .verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-c"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
  }

  @Test
  void registerInTransaction_locksAgentRowBeforeReadingInventory() {
    AgentRegistryFacade facade = facadeForReplacement();

    facade.register(agentPrincipal(), requestOf(spec("pg-1")));

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(agentRegistryService, instanceService);
    order
        .verify(agentRegistryService)
        .upsertAgent(
            eq("agent-a"), eq("PROVIDER"), isNull(), isNull(), eq(1.0), any(Instant.class));
    order.verify(agentRegistryService).findAgentForUpdate("agent-a");
    order.verify(instanceService).listAgentInstances("agent-a");
  }

  @Test
  void register_endpointShapeRejectionNeverEntersTransaction() {
    AgentRegistryFacade transactionLeg = mock(AgentRegistryFacade.class);
    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            new AgentOperationProperties(),
            new EmbeddedAgentProperties(),
            auditService,
            mock(PoolFacade.class),
            () -> transactionLeg,
            ProductVersion.parse("1.2.3"));
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    doThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "minio endpoint must be a bare HTTP URL, got: http://localhost:9000/bucket"))
        .when(instanceService)
        .validateAgentInstance(
            "minio", "minio-bad", null, "http://localhost:9000/bucket", null, 10, null);

    AgentMessages.RegisterRequest request =
        requestOf(
            new AgentMessages.RegisterRequest.AgentInstanceSpec(
                "pg-ok",
                "postgresql",
                null,
                "jdbc:postgresql://pg-host:15432/kailash",
                null,
                10,
                null,
                null,
                null),
            new AgentMessages.RegisterRequest.AgentInstanceSpec(
                "minio-bad",
                "minio",
                null,
                "http://localhost:9000/bucket",
                null,
                10,
                null,
                null,
                null));

    assertThatThrownBy(() -> facade.register(agentPrincipal(), request))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
    verifyNoInteractions(transactionLeg);
  }

  @Test
  void register_rejectsAccountWithoutPool() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-relay", null, null);
    when(userManagementService.requireByUsername("agent-relay")).thenReturn(account);

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "0.0.1",
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, null, null, null)));

    assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-relay", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("carries no agent pool");
  }

  @Test
  void register_rejectsTenantPoolWithoutTenant() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-ten", "TENANT", null);
    when(userManagementService.requireByUsername("agent-ten")).thenReturn(account);

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "0.0.1",
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, "site-main", null, null)));

    assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-ten", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("carries no tenant");
  }

  @Test
  void register_replacesFullSet() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.listAgentInstances("agent-a"))
        .thenReturn(List.of(agentRow("pg-a"), agentRow("pg-b")));

    facade.register(agentPrincipal(), requestOf(spec("pg-a"), spec("pg-c")));

    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-a"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-c"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
    verify(instanceService).retireUnreportedInstance("postgresql", "pg-b", "agent-a");
    verify(instanceService, never()).retireUnreportedInstance("postgresql", "pg-a", "agent-a");
    verify(instanceService, never()).retireUnreportedInstance("postgresql", "pg-c", "agent-a");
  }

  @Test
  void register_refusesWhenRemovedInstanceHasActiveSlot() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.listAgentInstances("agent-a"))
        .thenReturn(List.of(agentRow("pg-a"), agentRow("pg-b")));
    org.mockito.Mockito.doThrow(
            new ConflictException(
                SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
                "instance postgresql/pg-b has 2 active slots"))
        .when(instanceService)
        .retireUnreportedInstance("postgresql", "pg-b", "agent-a");

    assertThatThrownBy(
            () -> facade.register(agentPrincipal(), requestOf(spec("pg-a"), spec("pg-c"))))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("pg-b")
        .hasMessageContaining("active slots");
  }

  @Test
  void register_ownershipConflictAuditsFailureAndRethrows() {
    AgentRegistryFacade facade = facadeForReplacement();
    org.mockito.Mockito.doThrow(
            new ConflictException(
                SlotErrorCode.INSTANCE_AGENT_MISMATCH,
                "instance postgresql/pg-own is owned by agent public-agent; registration by agent"
                    + " agent-a rejected"))
        .when(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-own"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());

    InstanceEntity owned = new InstanceEntity();
    owned.setCategory("postgresql");
    owned.setName("pg-own");
    owned.setAgentId("public-agent");
    when(instanceService.findInstance("postgresql", "pg-own")).thenReturn(Optional.of(owned));

    assertThatThrownBy(() -> facade.register(agentPrincipal(), requestOf(spec("pg-own"))))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("owned by agent public-agent");

    verify(auditService)
        .record(
            argThat(
                record ->
                    record.eventType() == AuditEventType.INSTANCE_REGISTER
                        && AuditEventRecord.OUTCOME_FAILURE.equals(record.outcome())
                        && "agent-a".equals(record.operator())
                        && "postgresql".equals(record.category())
                        && "pg-own".equals(record.resourceName())
                        && record.detailJson().contains("public-agent")
                        && record.detailJson().contains("agent-a")));
  }

  @Test
  void registerEmbedded_ownershipConflictAuditsFailureAndRethrows() {
    AgentRegistryFacade facade = facade();
    ConflictException conflict =
        new ConflictException(
            SlotErrorCode.INSTANCE_AGENT_MISMATCH,
            "instance postgresql/pg-own is owned by agent public-agent; registration by agent"
                + " agent-embedded rejected");
    doThrow(conflict)
        .when(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-own"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-embedded"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
    InstanceEntity owned = new InstanceEntity();
    owned.setCategory("postgresql");
    owned.setName("pg-own");
    owned.setAgentId("public-agent");
    when(instanceService.findInstance("postgresql", "pg-own")).thenReturn(Optional.of(owned));

    assertThatThrownBy(() -> facade.registerEmbedded(requestOf(spec("pg-own")))).isSameAs(conflict);

    verify(auditService)
        .record(
            argThat(
                record ->
                    record.eventType() == AuditEventType.INSTANCE_REGISTER
                        && AuditEventRecord.OUTCOME_FAILURE.equals(record.outcome())
                        && "agent-embedded".equals(record.operator())
                        && "postgresql".equals(record.category())
                        && "pg-own".equals(record.resourceName())
                        && record.detailJson().contains("public-agent")
                        && record.detailJson().contains("agent-embedded")));
  }

  @Test
  void register_passesSupportedVersionsToPersistence() {
    AgentRegistryFacade facade = facadeForReplacement();
    AgentMessages.RegisterRequest.AgentInstanceSpec spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-a", "postgresql", "17", "pg:5432", null, 10, null, null, List.of("17", "16"));

    facade.register(agentPrincipal(), requestOf(spec));

    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-a"),
            eq("17"),
            anyString(),
            isNull(),
            eq(10),
            argThat((java.util.List<String> versions) -> List.of("17", "16").equals(versions)),
            eq("agent-a"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            isNull(),
            isNull());
  }

  @Test
  void register_rejectsAgentNewerThanEngine() {
    AgentRegistryFacade transactionLeg = mock(AgentRegistryFacade.class);
    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            new AgentOperationProperties(),
            new EmbeddedAgentProperties(),
            auditService,
            mock(PoolFacade.class),
            () -> transactionLeg,
            ProductVersion.parse("1.2.3"));

    for (String agentVersion : List.of("1.2.4", "1.3.0", "2.0.0")) {
      assertThatThrownBy(
              () -> facade.register(agentPrincipal(), requestOf(agentVersion, spec("pg-1"))))
          .isInstanceOfSatisfying(
              ConflictException.class,
              e -> {
                assertThat(e.getErrorCode()).isEqualTo(AgentErrorCode.AGENT_VERSION_INCOMPATIBLE);
                assertThat(e.getMessage()).contains("agent version " + agentVersion);
                assertThat(e.getMessage()).contains("control plane version 1.2.3");
              });
    }

    verifyNoInteractions(transactionLeg, instanceService);
  }

  @Test
  void register_acceptsEqualAndOlderAgentVersions() {
    AgentRegistryFacade facade = facadeForReplacement();

    for (String agentVersion : List.of("1.2.3", "1.2.0", "0.0.1")) {
      AgentMessages.RegisterResponse response =
          facade.register(agentPrincipal(), requestOf(agentVersion, spec("pg-1")));

      assertThat(response.engineVersion()).isEqualTo("1.2.3");
      assertThat(response.heartbeatIntervalSeconds()).isEqualTo(10);
    }

    verify(instanceService, org.mockito.Mockito.times(3))
        .validateAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            isNull(),
            eq("pg-pg-1:5432"),
            isNull(),
            eq(10),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            anyBoolean());
  }

  @Test
  void register_olderAgentVersionLogsBothVersionsAtInfo() {
    AgentRegistryFacade facade = facadeForReplacement();

    facade.register(agentPrincipal(), requestOf("1.2.0", spec("pg-1")));

    assertThat(
            facadeLogEvents.list.stream()
                .filter(event -> event.getFormattedMessage().contains("older agent version"))
                .toList())
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("agentId=agent-a")
                  .contains("agentVersion=1.2.0")
                  .contains("engineVersion=1.2.3");
            });
  }

  @Test
  void register_equalAgentVersionDoesNotLogOlderVersion() {
    AgentRegistryFacade facade = facadeForReplacement();

    facade.register(agentPrincipal(), requestOf("1.2.3", spec("pg-1")));

    assertThat(facadeLogEvents.list)
        .noneMatch(event -> event.getFormattedMessage().contains("older agent version"));
  }

  @Test
  void register_constructsResponseAfterTransactionCompletes() {
    AgentOperationProperties properties = spy(new AgentOperationProperties());
    AgentRegistryFacade transactionLeg = mock(AgentRegistryFacade.class);
    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            properties,
            new EmbeddedAgentProperties(),
            auditService,
            mock(PoolFacade.class),
            () -> transactionLeg,
            ProductVersion.parse("1.2.3"));
    when(userManagementService.requireByUsername("agent-a"))
        .thenReturn(agentAccount("agent-a", "PROVIDER", null));

    AgentMessages.RegisterResponse response =
        facade.register(agentPrincipal(), requestOf(spec("pg-1")));

    InOrder order = inOrder(transactionLeg, properties);
    order
        .verify(transactionLeg)
        .registerInTransaction(
            eq("agent-a"), eq("PROVIDER"), isNull(), isNull(), eq(1.0), anyList(), isNull());
    order.verify(properties).getHeartbeatInterval();
    assertThat(response.engineVersion()).isEqualTo("1.2.3");
    assertThat(response.heartbeatIntervalSeconds()).isEqualTo(10);
  }

  @Test
  void register_returnsEngineVersionAndHeartbeatInterval() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatInterval(java.time.Duration.ofSeconds(17));
    AgentRegistryFacade facade = facade(properties);
    when(userManagementService.requireByUsername("agent-a"))
        .thenReturn(agentAccount("agent-a", "PROVIDER", null));

    AgentMessages.RegisterResponse response =
        facade.register(agentPrincipal(), requestOf(spec("pg-1")));

    assertThat(response.engineVersion()).isEqualTo("1.2.3");
    assertThat(response.heartbeatIntervalSeconds()).isEqualTo(17);
  }

  @Test
  void registerEmbedded_doesNotCompareVersions() {
    AgentRegistryFacade facade = facade();

    facade.registerEmbedded(requestOf("9.9.9", spec("pg-1")));

    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            isNull(),
            eq("pg-pg-1:5432"),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-embedded"),
            isNull(),
            isNull(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any());
  }

  @Test
  void register_writesPoolMetadataAndOverwritesAgentSwitches() {
    AgentRegistryFacade facade = facadeForReplacement();
    AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration pool =
        new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
            3,
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup("app", false, 2),
                new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                    "shared_it", true, 1)));
    AgentMessages.RegisterRequest.AgentInstanceSpec spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-1",
            "postgresql",
            "18",
            "jdbc:postgresql://pg-1:5432/kailash",
            null,
            10,
            null,
            null,
            List.of("18"),
            List.of("EMPTY_POOL"),
            pool,
            "jdbc:postgresql://pgbouncer:6432/kailash",
            8,
            4);
    when(instanceService.persistAgentInstance(
            anyString(),
            anyString(),
            any(),
            anyString(),
            any(),
            any(),
            any(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(new InstanceService.RegisteredInstanceHealth(true, null, false));
    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "1.2.3",
            List.of(spec),
            new AgentMessages.RegisterRequest.PoolSwitches(
                new AgentMessages.RegisterRequest.LayerSwitch(true),
                new AgentMessages.RegisterRequest.LayerSwitch(false)));

    facade.register(agentPrincipal(), request);

    verify(agentRegistryService)
        .upsertAgent(
            eq("agent-a"),
            eq("PROVIDER"),
            isNull(),
            isNull(),
            eq(1.0),
            any(Instant.class),
            eq(true),
            eq(false));
    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-1"),
            eq("18"),
            eq("jdbc:postgresql://pg-1:5432/kailash"),
            isNull(),
            eq(10),
            eq(List.of("18")),
            eq("agent-a"),
            isNull(),
            isNull(),
            eq(List.of("EMPTY_POOL")),
            eq(3),
            argThat(json -> json.contains("shared_it") && !json.contains("poolEndpoint")),
            eq("jdbc:postgresql://pgbouncer:6432/kailash"),
            eq(8),
            any());
  }

  @Test
  void register_secondaryDefenseRejectsIllegalPoolListBeforeTransaction() {
    AgentRegistryFacade facade = facadeForReplacement();
    AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration pool =
        new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
            1,
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                    "bad-name", false, 1)));
    AgentMessages.RegisterRequest.AgentInstanceSpec spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-1",
            "postgresql",
            "18",
            "jdbc:postgresql://pg-1:5432/kailash",
            null,
            10,
            null,
            null,
            List.of("18"),
            List.of("EMPTY_POOL"),
            pool,
            "jdbc:postgresql://pgbouncer:6432/kailash",
            8,
            4);
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "invalid schemaSuffix"))
        .when(instanceService)
        .validateAgentInstance(
            anyString(),
            anyString(),
            any(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            org.mockito.ArgumentMatchers.anyBoolean());
    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            "1.2.3",
            List.of(spec),
            new AgentMessages.RegisterRequest.PoolSwitches(
                new AgentMessages.RegisterRequest.LayerSwitch(true), null));

    assertThatThrownBy(() -> facade.register(agentPrincipal(), request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("schemaSuffix");
    verifyNoInteractions(agentRegistryService);
  }

  @Test
  void enginePoolValidationRejectsAllIllegalShapes() {
    List<AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration> invalid =
        List.of(
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(3, null),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(3, List.of()),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
                3,
                List.of(
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "app", false, 0))),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
                3,
                List.of(
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "app", false, 1),
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "app", false, 1))),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
                3,
                List.of(
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "app", false, 2),
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "other", false, 2))),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
                3,
                List.of(
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "bad-name", false, 1))),
            new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
                3,
                List.of(
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        "a".repeat(52), false, 1))));
    for (AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration pool : invalid) {
      assertThatThrownBy(() -> InstanceService.validatePoolDeclaration(pool, null))
          .isInstanceOf(BadRequestException.class);
    }
  }

  private AgentRegistryFacade facadeForReplacement() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    return facade;
  }

  private static com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser agentPrincipal() {
    return new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
        "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null);
  }

  private static AgentMessages.RegisterRequest.AgentInstanceSpec spec(String name) {
    return new AgentMessages.RegisterRequest.AgentInstanceSpec(
        name,
        "postgresql",
        null,
        "pg-" + name + ":5432",
        null,
        10,
        null,
        null,
        null,
        null,
        null,
        null,
        8,
        4);
  }

  private static AgentMessages.RegisterRequest requestOf(
      AgentMessages.RegisterRequest.AgentInstanceSpec... specs) {
    return requestOf("1.2.3", specs);
  }

  private static AgentMessages.RegisterRequest requestOf(
      String agentVersion, AgentMessages.RegisterRequest.AgentInstanceSpec... specs) {
    return new AgentMessages.RegisterRequest(agentVersion, List.of(specs));
  }

  private static InstanceEntity agentRow(String name) {
    InstanceEntity row = new InstanceEntity();
    row.setCategory("postgresql");
    row.setName(name);
    row.setAgentId("agent-a");
    return row;
  }

  @Test
  void alertLongDownAgent_missingRow_noOp() {

    when(agentRegistryService.findAgent("ghost")).thenReturn(java.util.Optional.empty());

    org.assertj.core.api.Assertions.assertThatCode(
            () -> facade().alertLongDownAgent("ghost", Instant.now()))
        .doesNotThrowAnyException();
    org.mockito.Mockito.verifyNoInteractions(auditService);
  }

  @Test
  void register_ownershipConflict_conflictInstanceNotLocatable_warnsAndAuditsFailure() {

    AgentRegistryFacade facade = facade();
    when(userManagementService.requireByUsername("agent-a"))
        .thenReturn(agentAccount("agent-a", "PROVIDER", null));
    when(instanceService.findInstance(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(java.util.Optional.empty());
    org.mockito.Mockito.doThrow(
            new com.wxcount.common.exception.ConflictException(
                com.wxcount.kailash.sdk.error.SlotErrorCode.INSTANCE_AGENT_MISMATCH,
                "instance demo/demo-1 is owned by agent someone-else"))
        .when(instanceService)
        .persistAgentInstance(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any());

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    new AgentMessages.RegisterRequest(
                        "0.0.1",
                        java.util.List.of(
                            new AgentMessages.RegisterRequest.AgentInstanceSpec(
                                "demo-1", "demo", null, "stub://x", null, 5, null, null, null)))))
        .isInstanceOf(com.wxcount.common.exception.ConflictException.class);

    org.assertj.core.api.Assertions.assertThat(facadeLogEvents.list)
        .anyMatch(
            event ->
                event.getFormattedMessage().contains("ownership-conflict instance not locatable"));

    org.mockito.ArgumentCaptor<com.wxcount.kailash.engine.audit.service.AuditEventRecord>
        clashCaptor =
            org.mockito.ArgumentCaptor.forClass(
                com.wxcount.kailash.engine.audit.service.AuditEventRecord.class);
    org.mockito.Mockito.verify(auditService).record(clashCaptor.capture());
    org.assertj.core.api.Assertions.assertThat(clashCaptor.getValue().eventType())
        .isEqualTo(com.wxcount.kailash.sdk.audit.AuditEventType.INSTANCE_REGISTER);
    org.assertj.core.api.Assertions.assertThat(clashCaptor.getValue().outcome())
        .isEqualTo(com.wxcount.kailash.engine.audit.service.AuditEventRecord.OUTCOME_FAILURE);
    org.assertj.core.api.Assertions.assertThat(clashCaptor.getValue().failureReason())
        .contains("someone-else");
  }
}
