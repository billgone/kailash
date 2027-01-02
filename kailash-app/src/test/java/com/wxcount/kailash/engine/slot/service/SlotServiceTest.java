/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditQueryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.AffinityService;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSeedPayload;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SlotServiceTest {

  private static final String OWNER_ID = "u2";

  private SlotRepository slotStore;
  private SnapshotRepository snapshotStore;
  private SlotDriver driver;
  private InstanceService instances;
  private RelayLifecycle relayLifecycle;
  private AuditService auditService;
  private CredentialGroupRepository groupRepository;
  private AffinityService affinityService;
  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @AfterEach
  void tearDownAuth() {
    AuthContext.clear();
  }

  @BeforeEach
  void setUp() {

    AuthContext.set(String.valueOf(OWNER_ID), "it-runner", UserRole.USER);
    slotStore = LoopbackRepositories.slotRepository();
    snapshotStore = LoopbackRepositories.snapshotRepository();
    instances = mock(InstanceService.class);

    when(instances.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(ServiceTestStubs.placedOn("engine-test", "it-instance"));
    when(instances.findInstance("engine-test", "it-instance"))
        .thenReturn(Optional.of(ServiceTestStubs.instanceRow("engine-test", "it-instance")));
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn("engine-test");

    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));
    relayLifecycle = mock(RelayLifecycle.class);
    service = newService(fixedProvider(relayLifecycle));
  }

  @Test
  void pooledPgSelection_requiresPgNoCredentialsNoSnapshotAndNotEmptyFalse() {
    var spec = new com.wxcount.kailash.plugin.pg.PgSlotSpec("app", null);
    spec.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(null, null));
    assertThat(SlotService.isPooledPgRequest(spec, null)).isTrue();
    spec.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(false, null));
    assertThat(SlotService.isPooledPgRequest(spec, null)).isFalse();
    spec.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(true, null));
    assertThat(
            SlotService.isPooledPgRequest(spec, new InstanceService.SnapshotAffinity(null, null)))
        .isFalse();
    spec.setRequestedCredentials(new SlotCredentials("user", "Strong-Passw0rd!", null));
    assertThat(SlotService.isPooledPgRequest(spec, null)).isFalse();
    spec.setRequestedCredentials(null);
    spec.setPool(null);
    assertThat(SlotService.isPooledPgRequest(spec, null)).isFalse();
    var other = new EngineTestSlotSpec("idx", null);
    other.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(true, null));
    assertThat(SlotService.isPooledPgRequest(other, null)).isFalse();
  }

  @Test
  void poolSelection_rejectsNonPgRequestedCredentialsAndInitialized() {
    var pg = new com.wxcount.kailash.plugin.pg.PgSlotSpec("app", null);
    pg.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(true, null));
    org.assertj.core.api.Assertions.assertThatCode(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "validatePoolSelection", "postgresql", pg))
        .doesNotThrowAnyException();

    pg.setRequestedCredentials(new SlotCredentials("user", "Strong-Passw0rd!", null));
    assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "validatePoolSelection", "postgresql", pg))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pool.empty=true 不支持 requestedCredentials");

    var other = new EngineTestSlotSpec("idx", null);
    other.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(true, null));
    assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "validatePoolSelection", "engine-test", other))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("不支持空资源池");

    pg.setRequestedCredentials(null);
    pg.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(null, true));
    assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "validatePoolSelection", "postgresql", pg))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("当前版本不支持已初始化资源池");
  }

  @Test
  void invalidPoolSelectionFailsBeforeFullTotalCapacityCheck() {
    org.springframework.test.util.ReflectionTestUtils.setField(
        service,
        "environment",
        new MockEnvironment().withProperty("kailash.slot.engine-test.max-total", "1"));
    when(instances.lockAllForCategory("engine-test"))
        .thenThrow(
            new com.wxcount.common.exception.ServiceUnavailableException(
                SlotErrorCode.NO_CAPACITY, "full"));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx", null);
    spec.setTimeoutSeconds(600);
    spec.setPool(new com.wxcount.kailash.sdk.dto.PoolSpec(null, true));

    assertThatThrownBy(() -> service.validateAcquireRequest(new AcquireRequest(spec), null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("当前版本不支持已初始化资源池");
    verify(instances, never()).lockAllForCategory("engine-test");
  }

  @Test
  void poolTranslationAndResolverHelpers_returnRealValuesOrFailFast() {
    assertThat(SlotService.poolSpecInvalid("test"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pool.empty=true 无法交付：test");
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx", new EngineTestSeedSpec(false));
    assertThat(service.seedPayloadOf(spec)).isNotNull();
    assertThat(service.shellSpecOf(spec)).isNotNull();
    assertThatThrownBy(() -> service.resolveInstanceDriver("engine-test", "it-instance"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class);
  }

  @Test
  void createPooledSlot_copiesEveryResourceIdentityAndStableStatus() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("pooled", null);
    spec.setTimeoutSeconds(600);
    var request = new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "pool-key");
    var resource = poolResource("pool-resource");
    resource.setPrepareEndpoint("http://admin:19000");
    resource.setPreparePoolEndpoint("jdbc:postgresql://pooler:6432/db");
    var out =
        new AcquireResult(
            new SlotCredentials("role", "secret", null),
            "kg_final",
            new EngineTestConnection(),
            resource.getId(),
            7L,
            4L);

    SlotEntity slot =
        service.createPooledSlot(
            request,
            OWNER_ID,
            PlacementIdentity.PLATFORM,
            ServiceTestStubs.instanceRow("engine-test", "it-instance"),
            resource,
            out,
            SlotStatus.ALLOCATED);

    assertThat(slot.getIdempotencyKey()).isEqualTo("pool-key");
    assertThat(slot.getPoolResourceId()).isEqualTo("pool-resource");
    assertThat(slot.getPoolResourceGeneration()).isEqualTo(7L);
    assertThat(slot.getPoolPrepareEndpoint()).isEqualTo("http://admin:19000");
    assertThat(slot.getPoolPreparePoolEndpoint()).isEqualTo("jdbc:postgresql://pooler:6432/db");
    assertThat(slot.getResourceName()).isEqualTo("kg_final");
    assertThat(slot.getCredentials()).isEqualTo(out.credentials());
    assertThat(slot.getConnection()).isEqualTo(out.connection());
    assertThat(slot.getResourceGeneration()).isEqualTo(1);
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(slot.getPrevStatus()).isNull();
    assertThat(slot.getStateChangedAt()).isNotNull();
    assertThat(slotStore.findById(slot.getSlotId())).contains(slot);
    when(slotStore.findByOwnerAndCategoryAndIdempotencyKey(OWNER_ID, "engine-test", "pool-key"))
        .thenAnswer(
            inv ->
                slotStore.findAll().stream()
                    .filter(
                        row ->
                            OWNER_ID.equals(row.getOwner())
                                && "engine-test".equals(row.getCategory())
                                && "pool-key".equals(row.getIdempotencyKey()))
                    .findFirst());
    assertThat(service.findIdempotentSlot(OWNER_ID, "engine-test", "pool-key")).contains(slot);

    SlotEntity allocating =
        service.createPooledSlot(
            request,
            OWNER_ID,
            PlacementIdentity.PLATFORM,
            ServiceTestStubs.instanceRow("engine-test", "it-instance"),
            resource,
            out,
            SlotStatus.ALLOCATING);
    assertThat(allocating.getResourceGeneration()).isZero();
    assertThat(allocating.getStatus()).isEqualTo(SlotStatus.ALLOCATING);
  }

  @Test
  void pooledPlaceholder_completionRequiresMatchingGenerationAndAdvancesIt() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("pooled", new EngineTestSeedSpec(false));
    spec.setTimeoutSeconds(600);
    var request = new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "placeholder-key");
    var resource = poolResource("pool-resource");
    resource.setNextSchemaName("kg_next");
    resource.setNextRoleName("next_role");
    resource.setNextPassword("next_secret");
    SlotEntity placeholder =
        service.createPooledPlaceholder(
            request,
            OWNER_ID,
            PlacementIdentity.PLATFORM,
            ServiceTestStubs.instanceRow("engine-test", "it-instance"),
            resource,
            false);
    assertThat(placeholder.getStatus()).isEqualTo(SlotStatus.ALLOCATING);
    assertThat(placeholder.getConnection()).isNull();
    assertThat(placeholder.getResourceGeneration()).isZero();
    assertThat(placeholder.getResourceName()).isEqualTo("kg_next");
    assertThat(placeholder.getCredentials())
        .isEqualTo(new SlotCredentials("next_role", "next_secret", null));
    assertThat(placeholder.getPoolResourceId()).isEqualTo("pool-resource");
    assertThat(placeholder.getPoolResourceGeneration()).isEqualTo(7L);
    assertThat(placeholder.getPoolPrepareEndpoint()).isEqualTo("http://admin:19000");
    assertThat(placeholder.getPoolPreparePoolEndpoint())
        .isEqualTo("jdbc:postgresql://pooler:6432/db");
    when(slotStore.findFirstByPoolResourceIdAndStatus("pool-resource", SlotStatus.ALLOCATING))
        .thenAnswer(
            inv ->
                slotStore.findAll().stream()
                    .filter(
                        row ->
                            "pool-resource".equals(row.getPoolResourceId())
                                && row.getStatus() == SlotStatus.ALLOCATING)
                    .findFirst());
    assertThat(service.findColdStartPlaceholder("pool-resource")).contains(placeholder);
    assertThat(service.findColdStartPlaceholder("missing")).isEmpty();
    assertThat(service.lockSlot(placeholder.getSlotId())).contains(placeholder);
    assertThat(service.lockSlot("missing")).isEmpty();

    var wrong =
        new AcquireResult(null, "kg_wrong", new EngineTestConnection(), "pool-resource", 9L, 5L);
    assertThatThrownBy(
            () ->
                service.completeColdStartPlaceholder(
                    placeholder.getSlotId(),
                    wrong,
                    true,
                    System.currentTimeMillis(),
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("cold-start placeholder changed before completion");
    var wrongResource =
        new AcquireResult(null, "kg_wrong", new EngineTestConnection(), "other-resource", 8L, 5L);
    assertThatThrownBy(
            () ->
                service.completeColdStartPlaceholder(
                    placeholder.getSlotId(),
                    wrongResource,
                    true,
                    System.currentTimeMillis(),
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("cold-start placeholder changed before completion");
    var missingGeneration =
        new AcquireResult(null, "kg_wrong", new EngineTestConnection(), "pool-resource", null, 5L);
    assertThatThrownBy(
            () ->
                service.completeColdStartPlaceholder(
                    placeholder.getSlotId(),
                    missingGeneration,
                    true,
                    System.currentTimeMillis(),
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("cold-start placeholder changed before completion");
    placeholder.setStatus(SlotStatus.ALLOCATED);
    assertThatThrownBy(
            () ->
                service.completeColdStartPlaceholder(
                    placeholder.getSlotId(),
                    new AcquireResult(
                        null, "kg_wrong", new EngineTestConnection(), "pool-resource", 8L, 5L),
                    true,
                    System.currentTimeMillis(),
                    PlacementIdentity.PLATFORM))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("cold-start placeholder changed before completion");
    placeholder.setStatus(SlotStatus.ALLOCATING);
    placeholder.setPrevStatus(SlotStatus.PROVISIONING);
    Instant staleState = Instant.parse("2020-01-01T00:00:00Z");
    placeholder.setStateChangedAt(staleState);
    var completedResult =
        new AcquireResult(
            new SlotCredentials("role", "secret", null),
            "kg_final",
            new EngineTestConnection(),
            "pool-resource",
            8L,
            5L);
    SlotEntity completed =
        service.completeColdStartPlaceholder(
            placeholder.getSlotId(),
            completedResult,
            true,
            System.currentTimeMillis(),
            PlacementIdentity.PLATFORM);
    assertThat(completed.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(completed.getResourceName()).isEqualTo("kg_final");
    assertThat(completed.getCredentials()).isEqualTo(completedResult.credentials());
    assertThat(completed.getConnection()).isEqualTo(completedResult.connection());
    assertThat(completed.getPoolResourceGeneration()).isEqualTo(8L);
    assertThat(completed.getResourceGeneration()).isEqualTo(1);
    assertThat(completed.getPrevStatus()).isNull();
    assertThat(completed.getStateChangedAt()).isAfter(staleState);
    verify(auditService).record(any());
    assertThat(service.findColdStartPlaceholder("pool-resource")).isEmpty();

    EngineTestSlotSpec unseededSpec = new EngineTestSlotSpec("unseeded", null);
    unseededSpec.setTimeoutSeconds(600);
    SlotEntity unseeded =
        service.createPooledPlaceholder(
            new AcquireRequest(unseededSpec),
            OWNER_ID,
            PlacementIdentity.PLATFORM,
            ServiceTestStubs.instanceRow("engine-test", "it-instance"),
            poolResource("pool-resource-2"),
            false);
    SlotEntity allocated =
        service.completeColdStartPlaceholder(
            unseeded.getSlotId(),
            new AcquireResult(
                null, "kg_allocated", new EngineTestConnection(), "pool-resource-2", 8L, 5L),
            false,
            System.currentTimeMillis(),
            PlacementIdentity.PLATFORM);
    assertThat(allocated.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    service.deleteSlot(allocated.getSlotId());
    assertThat(slotStore.findById(allocated.getSlotId())).isEmpty();
  }

  @Test
  void pooledSuccess_requiresStableStatusAndRecordsAffinityForTenantClient() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("pooled", null);
    spec.setTimeoutSeconds(600);
    var resource = poolResource("pool-resource");
    var out =
        new AcquireResult(null, "kg_final", new EngineTestConnection(), resource.getId(), 7L, 4L);
    SlotEntity slot =
        service.createPooledSlot(
            new AcquireRequest(spec),
            OWNER_ID,
            PlacementIdentity.PLATFORM,
            ServiceTestStubs.instanceRow("engine-test", "it-instance"),
            resource,
            out,
            SlotStatus.ALLOCATED);
    slot.setTenantId("tenant-a");
    var identity = new PlacementIdentity("tenant-a", "client-a");
    service.recordPooledAcquireSuccess(slot, System.currentTimeMillis(), identity);
    verify(auditService).record(any());
    verify(affinityService)
        .remember(eq("tenant-a"), eq("client-a"), eq("engine-test"), eq("it-instance"), any());
    slot.setStatus(SlotStatus.ALLOCATING);
    assertThatThrownBy(
            () -> service.recordPooledAcquireSuccess(slot, System.currentTimeMillis(), identity))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("requires a stable slot status");
  }

  @Test
  void pooledDriverAcquireAndProvision_usePersistedIdentityAndPoolAttempt() {
    var prewarm = mock(com.wxcount.kailash.engine.pool.service.PoolPrewarmService.class);
    when(prewarm.requireAttempt("pool-resource")).thenReturn(4L);
    @SuppressWarnings("unchecked")
    org.springframework.beans.factory.ObjectProvider<
            com.wxcount.kailash.engine.pool.service.PoolPrewarmService>
        providers = mock(org.springframework.beans.factory.ObjectProvider.class);
    when(providers.getObject()).thenReturn(prewarm);
    org.springframework.test.util.ReflectionTestUtils.setField(
        service, "poolPrewarmServices", providers);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("pooled", new EngineTestSeedSpec(false));
    spec.setTimeoutSeconds(600);
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("pooled-slot");
    slot.setCategory("engine-test");
    slot.setInstanceName("it-instance");
    slot.setSpec(spec);
    slot.setResourceName("kg_final");
    slot.setCredentials(new SlotCredentials("role", "secret", null));
    slot.setConnection(new EngineTestConnection());
    slot.setPoolResourceId("pool-resource");
    slot.setPoolResourceGeneration(7L);
    slot.setCreatedAt(Instant.now().minusSeconds(1));
    var instance = ServiceTestStubs.instanceRow("engine-test", "it-instance");
    instance.setAgentId("agent-1");
    when(instances.findInstance("engine-test", "it-instance")).thenReturn(Optional.of(instance));

    AcquireResult out = service.driverAcquire(slot, null);
    assertThat(out.poolResourceId()).isEqualTo("pool-resource");
    assertThat(out.poolGeneration()).isEqualTo(7L);
    assertThat(out.poolAttempt()).isEqualTo(4L);
    assertThat(out.credentials()).isEqualTo(slot.getCredentials());
    assertThat(out.resourceName()).isEqualTo("kg_final");
    assertThat(out.connection()).isEqualTo(slot.getConnection());
    verify(driver, never()).acquire(any(ShellRequest.class));
    assertThatThrownBy(() -> service.driverAcquire(slot, "snapshot-ref"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("当前版本不支持池化快照申请");

    service.driverProvisionAfterAcquire(slot, out);
    ArgumentCaptor<SeedRequest> seed = ArgumentCaptor.forClass(SeedRequest.class);
    verify(driver).provision(seed.capture(), any());
    assertThat(seed.getValue().slotId()).isEqualTo("pool-resource");
    assertThat(seed.getValue().poolResourceId()).isEqualTo("pool-resource");
    assertThat(seed.getValue().poolGeneration()).isEqualTo(7L);
    assertThat(seed.getValue().poolAttempt()).isEqualTo(4L);
    assertThat(seed.getValue().agentId()).isEqualTo("agent-1");
  }

  @Test
  void pooledRelease_usesRevokeAndCurrentAttemptWithAgentRouting() {
    var prewarm = mock(com.wxcount.kailash.engine.pool.service.PoolPrewarmService.class);
    when(prewarm.requireAttempt("pool-resource")).thenReturn(4L);
    @SuppressWarnings("unchecked")
    org.springframework.beans.factory.ObjectProvider<
            com.wxcount.kailash.engine.pool.service.PoolPrewarmService>
        providers = mock(org.springframework.beans.factory.ObjectProvider.class);
    when(providers.getObject()).thenReturn(prewarm);
    org.springframework.test.util.ReflectionTestUtils.setField(
        service, "poolPrewarmServices", providers);
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("pooled-slot");
    slot.setCategory("engine-test");
    slot.setInstanceName("it-instance");
    slot.setSpec(new EngineTestSlotSpec("pooled", null));
    slot.setPoolResourceId("pool-resource");
    slot.setPoolResourceGeneration(7L);
    slot.setCreatedAt(Instant.now().minusSeconds(1));
    var instance = ServiceTestStubs.instanceRow("engine-test", "it-instance");
    instance.setAgentId("agent-1");
    when(instances.findInstance("engine-test", "it-instance")).thenReturn(Optional.of(instance));

    service.driverPoolDeprovision(slot, 4L);

    ArgumentCaptor<ShellRequest> request = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver).deprovision(request.capture());
    assertThat(request.getValue().poolAction())
        .isEqualTo(com.wxcount.kailash.sdk.dto.PoolAction.REVOKE);
    assertThat(request.getValue().poolResourceId()).isEqualTo("pool-resource");
    assertThat(request.getValue().poolGeneration()).isEqualTo(7L);
    assertThat(request.getValue().poolAttempt()).isEqualTo(4L);
    assertThat(request.getValue().requestId()).startsWith("req-");
    assertThat(request.getValue().agentId()).isEqualTo("agent-1");
    service.recordPoolRelease(
        slot,
        AuditEventRecord.OUTCOME_SUCCESS,
        "done",
        TriggerSource.API,
        System.currentTimeMillis(),
        4L);
    service.recordPoolRelease(
        slot,
        AuditEventRecord.OUTCOME_FAILURE,
        "revoke failed",
        TriggerSource.API,
        System.currentTimeMillis(),
        4L);
    ArgumentCaptor<AuditEventRecord> audits = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(2)).record(audits.capture());
    assertThat(audits.getAllValues())
        .filteredOn(event -> AuditEventRecord.OUTCOME_SUCCESS.equals(event.outcome()))
        .singleElement()
        .satisfies(event -> assertThat(event.slotLifetimeMs()).isPositive());
    assertThat(audits.getAllValues())
        .filteredOn(event -> AuditEventRecord.OUTCOME_FAILURE.equals(event.outcome()))
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.slotLifetimeMs()).isNull();
              assertThat(event.failureReason()).isEqualTo("revoke failed");
            });

    slot.setInstanceName(null);
    service.driverPoolDeprovision(slot, 4L);
    ArgumentCaptor<ShellRequest> requests = ArgumentCaptor.forClass(ShellRequest.class);
    verify(driver, times(2)).deprovision(requests.capture());
    assertThat(requests.getAllValues())
        .extracting(ShellRequest::agentId)
        .containsExactly("agent-1", null);
  }

  private static com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity poolResource(
      String id) {
    var resource = new com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity();
    resource.setId(id);
    resource.setInstanceName("it-instance");
    resource.setGeneration(7);
    resource.setCurrentAttempt(4);
    resource.setPrepareEndpoint("http://admin:19000");
    resource.setPreparePoolEndpoint("jdbc:postgresql://pooler:6432/db");
    resource.setNextSchemaName("kg_next");
    resource.setNextRoleName("next_role");
    resource.setNextPassword("next_secret");
    return resource;
  }

  private SlotService newService(ObjectProvider<RelayLifecycle> relayProvider) {
    auditService = mock(AuditService.class);
    groupRepository = ServiceTestStubs.credentialGroupRepository();
    affinityService = mock(AffinityService.class);
    return new SlotService(
        new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
        slotStore,
        snapshotStore,
        SnapshotStoreProviders.empty(),
        enabledEnablement(),
        new SlotTimeoutProperties(),
        instances,
        mock(InstanceRepository.class),
        groupRepository,
        new MockEnvironment(),
        auditService,
        mock(AgentOperationService.class),
        mock(AgentRepository.class),
        relayProvider,
        mock(SnapshotQuotaGuard.class),
        affinityService,
        mock(AuditQueryService.class),
        row -> driver);
  }

  @Test
  void derivedAcquire_neverReadsOrCreatesCredentialGroup() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("derived", null);
    spec.setTimeoutSeconds(600);
    spec.setCallerApp("app");
    spec.setCallerRun("run");
    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);
    assertThat(slot.getCredentialGroupId()).isNull();
    verifyNoInteractions(groupRepository);
  }

  @Test
  void sharedAcquire_persistsCreatedCredentialGroupId() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("shared", null);
    spec.setTimeoutSeconds(600);
    spec.setRequestedCredentials(new SlotCredentials("group-user", "Strong-Passw0rd!", null));

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);

    assertThat(slot.getCredentialGroupId()).isEqualTo(1L);
    verify(groupRepository).saveAndFlush(any(CredentialGroupEntity.class));
  }

  @Test
  void acquire_invalidIdempotencyKey_failsBeforePlacement() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("invalid-key", null);
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "");

    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    request, OWNER_ID, null, PlacementIdentity.PLATFORM))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class);
    verify(instances, never()).selectAndLock(any(), any(), any(), any(), any());
  }

  @Test
  void acquire_validIdempotencyKey_isPersistedOnSlot() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("valid-key", null);
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "idem-1");

    SlotEntity slot =
        service.assembleAndPersistAllocating(request, OWNER_ID, null, PlacementIdentity.PLATFORM);

    assertThat(slot.getIdempotencyKey()).isEqualTo("idem-1");
  }

  @Test
  void acquire_providerFallback_persistsProviderFlag() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("provider", null);
    spec.setTimeoutSeconds(600);
    when(instances.selectAndLock(any(), any(), any(), any(), any()))
        .thenReturn(
            new PlacedInstance(
                ServiceTestStubs.instanceRow("engine-test", "it-instance"),
                List.of(),
                true,
                false));

    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, new PlacementIdentity("tenant-a", null));

    assertThat(slot.isProvider()).isTrue();
    assertThat(slot.getTenantId()).isEqualTo("tenant-a");
    ArgumentCaptor<AuditEventRecord> audit = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(audit.capture());
    assertThat(audit.getValue().detailJson()).contains("tenant-a", slot.getSlotId(), "engine-test");
  }

  @Test
  void finalizeAcquire_persistsBoundSnapshotId() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("snapshot", null);
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec);
    SlotEntity slot =
        service.assembleAndPersistAllocating(request, OWNER_ID, null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);

    SlotEntity finalized =
        service.finalizeAcquire(
            slot.getSlotId(),
            out,
            false,
            "snapshot-1",
            System.currentTimeMillis(),
            PlacementIdentity.PLATFORM);

    assertThat(finalized.getBoundSnapshotId()).isEqualTo("snapshot-1");
  }

  @Test
  void sweeperQueries_returnExpiredAndStuckRows() {
    SlotEntity expired = savedRow("slot-expired", SlotStatus.ALLOCATED);
    expired.setExpiresAt(Instant.now().minusSeconds(1));
    slotStore.save(expired);
    SlotEntity stuck = savedRow("slot-stuck", SlotStatus.ALLOCATING);
    stuck.setExpiresAt(Instant.now().plusSeconds(600));
    stuck.setStateChangedAt(Instant.now().minusSeconds(120));
    slotStore.save(stuck);

    assertThat(service.listExpiredSlots())
        .extracting(SlotEntity::getSlotId)
        .containsExactly("slot-expired");
    assertThat(service.listStuckTransitional(Duration.ofSeconds(60)))
        .extracting(SlotEntity::getSlotId)
        .containsExactly("slot-stuck");
  }

  @Test
  void finalizeAcquire_tenantClient_remembersAffinity() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("affinity", null);
    spec.setTimeoutSeconds(600);
    SlotEntity slot =
        service.assembleAndPersistAllocating(
            new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM);
    AcquireResult out = service.driverAcquire(slot, null);

    service.finalizeAcquire(
        slot.getSlotId(),
        out,
        false,
        null,
        System.currentTimeMillis(),
        new PlacementIdentity("tenant-a", "client-1"));

    verify(affinityService)
        .remember(
            eq("tenant-a"), eq("client-1"), eq("engine-test"), eq("it-instance"), anyString());
  }

  private static CategoryEnablement enabledEnablement() {
    return new CategoryEnablement(
        new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
        LoopbackRepositories.categoryEnablementRepository());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> absentProvider() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }

  @Test
  @DisplayName(
      "acquire with spec + non-empty seed: driver.acquire + driver.provision each called once, slot PROVISIONED, spec reference identical")
  void acquire_withNonEmptySeed_callsBothAndStoresProvisioned() {
    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", seed);
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec);

    SlotEntity result = acquire(request, OWNER_ID);

    verify(driver, times(1)).acquire(argThat(s -> s != null && "idx-1".equals(s.resourceName())));
    verify(driver, times(1))
        .provision(
            any(SeedRequest.class),
            argThat(p -> p instanceof EngineTestSeedPayload wrapped && wrapped.seed() == seed));
    assertThat(result.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(result.getSpec()).isSameAs(spec);
    assertThat(result.getResourceName()).isEqualTo("idx-1");
    assertThat(slotStore.findById(result.getSlotId())).isPresent();
    assertThat(slotStore.findById(result.getSlotId()).get().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
  }

  @Test
  @DisplayName("acquire spec.seed=null: driver.provision not called, slot ALLOCATED")
  void acquire_withNullSeed_callsProvisionNoOp_statusAllocated() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec);

    SlotEntity result = acquire(request, OWNER_ID);

    verify(driver, never()).provision( any(), any());

    assertThat(result.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  @DisplayName("acquire empty seed: only driver.acquire, slot ALLOCATED")
  void acquire_withEmptySeed_onlyCallsAcquire_statusAllocated() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-allocated", new EngineTestSeedSpec(true));
    spec.setTimeoutSeconds(600);
    AcquireRequest request = new AcquireRequest(spec);

    SlotEntity result = acquire(request, OWNER_ID);

    verify(driver)
        .acquire(
            argThat((ShellRequest r) -> r != null && "idx-allocated".equals(r.resourceName())));

    verify(driver, never()).provision( any(), any());

    assertThat(result.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(result.getResourceName()).isEqualTo("idx-allocated");
  }

  @Test
  @DisplayName(
      "acquire exception: driver.acquire throws -> propagates as-is, zero residue (no FAILED row)")
  void acquire_driverAcquireThrows_propagatesNoResidue() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);
    doThrow(new IllegalStateException("infra-down")).when(driver).acquire(any(ShellRequest.class));

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("infra-down");

    assertThat(slotStore.findAll())
        .as("acquire failure must not persist any slot (rollback = zero writes, no FAILED residue)")
        .isEmpty();
  }

  @Test
  @DisplayName("acquire slot.connection comes from AcquireResult write-back, not hardcoded")
  void acquire_connectionFromAcquireResult_notHardcoded() {
    EngineTestConnection connection = new EngineTestConnection();
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv ->
                new AcquireResult(
                    null, inv.getArgument(0, ShellRequest.class).resourceName(), connection));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-connection", null);
    spec.setTimeoutSeconds(600);

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getConnection()).isSameAs(connection);
  }

  @Test
  @DisplayName("provision pushes an ALLOCATED slot to PROVISIONED")
  void provision_allocatedSlot_canProvision() {
    SlotEntity allocated = acquireAllocated();

    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);
    provision(allocated, new ProvisionRequest(seed));

    assertThat(slotStore.findById(allocated.getSlotId()).get().getStatus())
        .isEqualTo(SlotStatus.PROVISIONED);
    verify(driver, times(1))
        .provision(
            any(SeedRequest.class),
            argThat(p -> p instanceof EngineTestSeedPayload wrapped && wrapped.seed() == seed));
  }

  @Test
  @DisplayName(
      "provision called again on a PROVISIONED slot: throws ConflictException(SLOT_STATE_CONFLICT)")
  void provision_provisionedSlot_throwsConflict() {

    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", seed);
    spec.setTimeoutSeconds(600);
    SlotEntity provisioned = acquire(new AcquireRequest(spec), OWNER_ID);
    assertThat(provisioned.getStatus()).isEqualTo(SlotStatus.PROVISIONED);

    assertThatThrownBy(
            () -> provision(provisioned, new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOf(ConflictException.class)
        .satisfies(
            t ->
                assertThat(((ConflictException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_STATE_CONFLICT));
  }

  @Test
  @DisplayName(
      "provision seed category mismatches slot category: 400 SPEC_FIELD_INVALID, driver not called, state unchanged")
  void provision_mismatchedSeedCategory_throwsBadRequest() {
    SlotEntity allocated = acquireAllocated();

    SeedSpec foreignSeed = mock(SeedSpec.class);
    when(foreignSeed.category()).thenReturn("other-category");

    assertThatThrownBy(() -> provision(allocated, new ProvisionRequest(foreignSeed)))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            t ->
                assertThat(((BadRequestException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));

    verify(driver, never()).provision( any(), any());

    assertThat(slotStore.findById(allocated.getSlotId()).get().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  @DisplayName(
      "provision driver failure: original exception propagates as-is, fail leg marks slot FAILED (terminal)")
  void provision_driverThrows_marksFailedAndRethrowsOriginal() {
    SlotEntity allocated = acquireAllocated();
    RuntimeException infraDown = new IllegalStateException("infra-down");
    doThrow(infraDown).when(driver).provision(any(), any());

    assertThatThrownBy(
            () -> provision(allocated, new ProvisionRequest(new EngineTestSeedSpec(false))))
        .isSameAs(infraDown);

    assertThat(slotStore.findById(allocated.getSlotId()).get().getStatus())
        .as(
            "provision failure must leave the row FAILED (terminal, kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §1)")
        .isEqualTo(SlotStatus.FAILED);
  }

  @Test
  @DisplayName("return PROVISIONED slot: driver.deprovision + physical slot deletion")
  void return_provisionedSlot_callsDeprovision_andDeletesSlot() {
    EngineTestSeedSpec seed = new EngineTestSeedSpec(true);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", seed);
    spec.setTimeoutSeconds(600);
    SlotEntity slot = acquire(new AcquireRequest(spec), OWNER_ID);
    String slotId = slot.getSlotId();

    release(slotId, TriggerSource.API);

    verify(driver, times(1)).deprovision(argThat(e -> e != null && slotId.equals(e.slotId())));
    assertThat(slotStore.findById(slotId)).isEmpty();
  }

  @Test
  @DisplayName(
      "return FAILED slot + driver.deprovision throws: revert leg restores FAILED, not deleted + rethrow")
  void return_failedSlot_cleansResource_butKeepsSlotIfCleanupFails() {
    String slotId = persistFailedSlot();

    doThrow(new IllegalStateException("cleanup-failed"))
        .when(driver)
        .deprovision(any(ShellRequest.class));

    assertThatThrownBy(() -> release(slotId, TriggerSource.API))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("cleanup-failed");

    assertThat(slotStore.findById(slotId))
        .as(
            "FAILED slot resource cleanup failed -> revert leg restores prev status, kept for retry")
        .isPresent();
    assertThat(slotStore.findById(slotId).get().getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(slotStore.findById(slotId).get().getPrevStatus())
        .as(
            "prevStatus cleared to null after revert (always-null invariant for non-transitional status)")
        .isNull();
  }

  @Test
  @DisplayName("return FAILED slot + driver.deprovision OK: physical deletion")
  void return_failedSlot_succeeds_deletesSlot() {
    String slotId = persistFailedSlot();

    release(slotId, TriggerSource.API);

    assertThat(slotStore.findById(slotId)).isEmpty();
  }

  @Test
  @DisplayName("return non-existent slotId: throws NotFoundException(SLOT_NOT_FOUND)")
  void return_nonExistentSlotId_throwsNotFound() {
    assertThatThrownBy(() -> release("nonexistent", TriggerSource.API))
        .isInstanceOf(NotFoundException.class)
        .satisfies(
            t ->
                assertThat(((NotFoundException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_NOT_FOUND));
  }

  @Test
  @DisplayName("return: cascades auto-delete snapshots, keeps template snapshots (D1')")
  void return_deletesSlotRow_cascadesAutoDeleteSnapshotsKeepsTemplate() {
    SlotRepository slotMeta = mock(SlotRepository.class);
    SnapshotRepository snapshotMeta = mock(SnapshotRepository.class);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = SnapshotStoreProviders.empty();
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("order-1");
    slot.setCategory("engine-test");
    slot.setOwner(OWNER_ID);
    slot.setSpec(new EngineTestSlotSpec("order-1", null));
    slot.setStatus(SlotStatus.PROVISIONED);

    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofHours(1)));
    when(slotMeta.findBySlotIdForUpdate("order-1")).thenReturn(Optional.of(slot));
    when(slotMeta.claimRelease(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              slot.setPrevStatus(slot.getStatus());
              slot.setStatus(SlotStatus.RELEASING);
              return 1;
            });

    SlotService orderService =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotMeta,
            snapshotMeta,
            snapshotStoreProvider,
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);

    SnapshotEntity baseline = new SnapshotEntity();
    baseline.setSnapshotId("snap-base");
    baseline.setSlotId("order-1");
    baseline.setSnapshotRef("ref-base");
    baseline.setAutoDeleteOnRelease(true);
    SnapshotEntity template = new SnapshotEntity();
    template.setSnapshotId("snap-tpl");
    template.setSlotId("order-1");
    template.setSnapshotRef("ref-tpl");
    template.setAutoDeleteOnRelease(false);
    when(snapshotMeta.findBySlotId("order-1")).thenReturn(List.of(baseline, template));

    release(orderService, "order-1", TriggerSource.API);

    verify(slotMeta).deleteById("order-1");

    verify(snapshotMeta).deleteById("snap-base");
    verify(snapshotMeta, never()).deleteById("snap-tpl");
  }

  @Test
  @DisplayName("return: closeSlot BEFORE deprovision and BEFORE row deletion (api reason)")
  void return_closesRelayBridgeBeforeDeprovisionAndRowDeletion() {
    SlotRepository slotMeta = mock(SlotRepository.class);
    SnapshotRepository snapshotMeta = mock(SnapshotRepository.class);
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("order-relay");
    slot.setCategory("engine-test");
    slot.setOwner(OWNER_ID);
    slot.setSpec(new EngineTestSlotSpec("order-relay", null));
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofHours(1)));
    when(slotMeta.findBySlotIdForUpdate("order-relay")).thenReturn(Optional.of(slot));
    when(slotMeta.claimRelease(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              slot.setPrevStatus(slot.getStatus());
              slot.setStatus(SlotStatus.RELEASING);
              return 1;
            });

    SlotService relayOrderService =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotMeta,
            snapshotMeta,
            SnapshotStoreProviders.empty(),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);

    release(relayOrderService, "order-relay", TriggerSource.API);

    InOrder inOrder = inOrder(relayLifecycle, driver, slotMeta);
    inOrder.verify(relayLifecycle).closeSlot("order-relay", "slot returned");
    inOrder.verify(driver).deprovision(argThat(s -> s != null && "order-relay".equals(s.slotId())));
    inOrder.verify(slotMeta).deleteById("order-relay");

    verify(snapshotMeta).findBySlotId("order-relay");

    verify(snapshotMeta, never()).deleteById( anyString());

  }

  @Test
  @DisplayName("return via SWEEPER trigger: closeSlot reason carries TTL semantics")
  void return_sweeperTrigger_closeSlotReasonDistinguishesTtl() {
    SlotRepository slotMeta = mock(SlotRepository.class);
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("order-ttl");
    slot.setCategory("engine-test");
    slot.setOwner(OWNER_ID);
    slot.setSpec(new EngineTestSlotSpec("order-ttl", null));
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofHours(1)));
    when(slotMeta.findBySlotIdForUpdate("order-ttl")).thenReturn(Optional.of(slot));
    when(slotMeta.claimRelease(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              slot.setPrevStatus(slot.getStatus());
              slot.setStatus(SlotStatus.RELEASING);
              return 1;
            });

    SlotService ttlService =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotMeta,
            mock(SnapshotRepository.class),
            SnapshotStoreProviders.empty(),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);

    release(ttlService, "order-ttl", TriggerSource.SWEEPER);

    verify(relayLifecycle).closeSlot("order-ttl", "slot ttl expired");
  }

  @Test
  @DisplayName("return without relay lifecycle bean: skipped silently, return completes")
  void return_withoutRelayBean_completes() {
    SlotService noRelayService = newService(absentProvider());
    SlotEntity slot = acquireAllocated();

    release(noRelayService, slot.getSlotId(), TriggerSource.API);

    assertThat(slotStore.findById(slot.getSlotId())).isEmpty();
  }

  @Test
  @DisplayName(
      "acquire: slot.resourceName comes from the spec.resourceName(slotId) polymorphic delegation")
  void acquire_resourceNameFromSpec_polymorphic() {

    EngineTestSlotSpec spec = new EngineTestSlotSpec("tenant_demo", new EngineTestSeedSpec(true));
    spec.setTimeoutSeconds(600);

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getResourceName()).isEqualTo("tenant_demo");
    assertThat(result.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  @DisplayName(
      "acquire unknown category: throws BadRequestException(UNKNOWN_CATEGORY), store not written")
  void acquire_unknownCategory_propagatesAndDoesNotStore() {
    SlotService unknownCategoryService =
        new SlotService(
            new SpecModuleRegistry(List.of()),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.empty(),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-1", null);
    spec.setTimeoutSeconds(600);

    assertThatThrownBy(
            () ->
                unknownCategoryService.assembleAndPersistAllocating(
                    new AcquireRequest(spec), OWNER_ID, null, PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            t ->
                assertThat(((BadRequestException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.UNKNOWN_CATEGORY));
    assertThat(slotStore.findAll()).isEmpty();
  }

  @Test
  @DisplayName(
      "provision unknown category: throws BadRequestException(UNKNOWN_CATEGORY), no transition, driver untouched")
  void provision_unknownCategory_propagatesBeforeTransition() {
    SlotService unknownCategoryService =
        new SlotService(
            new SpecModuleRegistry(List.of()),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.empty(),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);
    SlotEntity slot = acquireAllocated();

    assertThatThrownBy(
            () ->
                unknownCategoryService.claimProvisioning(
                    slot, new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.UNKNOWN_CATEGORY));
    assertThat(slotStore.findById(slot.getSlotId()).orElseThrow().getStatus())
        .isEqualTo(SlotStatus.ALLOCATED);
    verify(driver, never()).provision(any(), any());
  }

  @Test
  @DisplayName("acquire timeoutSeconds=0: 400 SPEC_FIELD_INVALID, driver.acquire not called")
  void acquire_timeoutZero_throwsBadRequest() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);
    spec.setTimeoutSeconds(0);

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeoutSeconds");

    verify(driver, never()).acquire( any( ShellRequest.class));

  }

  @Test
  @DisplayName("acquire timeoutSeconds=-5: 400 SPEC_FIELD_INVALID")
  void acquire_timeoutNegative_throwsBadRequest() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);
    spec.setTimeoutSeconds(-5);

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeoutSeconds");
  }

  @Test
  @DisplayName("acquire timeoutSeconds=3601 (> max 1h): 400 SPEC_FIELD_INVALID")
  void acquire_timeoutAboveMax_throwsBadRequest() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);
    spec.setTimeoutSeconds(3601);

    assertThatThrownBy(() -> acquire(new AcquireRequest(spec), OWNER_ID))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("timeoutSeconds");
  }

  @Test
  @DisplayName("acquire timeoutSeconds=3600: expiresAt = createdAt + 3600s")
  void acquire_validTimeout_expiresAtResolvedFromOverride() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);

    spec.setTimeoutSeconds(3600);
    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getExpiresAt()).isEqualTo(result.getCreatedAt().plusSeconds(3600));
  }

  @Test
  @DisplayName(
      "acquire: credentials/resourceName come from AcquireResult write-back (driver has final say on both)")
  void acquire_credentialsAndResourceNameFromAcquireResult() {
    SlotCredentials creds = new SlotCredentials("tenant-u", "tenant-p", null);
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(inv -> new AcquireResult(creds, "kg-driver-renamed"));
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-spec-name", null);
    spec.setTimeoutSeconds(600);

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getCredentials()).isEqualTo(creds);
    assertThat(result.getResourceName()).isEqualTo("kg-driver-renamed");
  }

  @Test
  @DisplayName("acquire: callerApp/callerRun columns come from the spec base fields")
  void acquire_callerColumnsFromSpec() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-caller", null);
    spec.setTimeoutSeconds(600);
    spec.setCallerApp("ci-app");
    spec.setCallerRun("run-42");

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getCallerApp()).isEqualTo("ci-app");
    assertThat(result.getCallerRun()).isEqualTo("run-42");
  }

  @Test
  @DisplayName(
      "disabled category: provision/snapshot/restore/release all -> 400 CATEGORY_DISABLED (checkEnabled gate)")
  void disabledCategory_rejectsAllSlotWrites() {
    SlotService disabled =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.empty(),
            disabledEnablement(),
            new SlotTimeoutProperties(),
            instances,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);
    SlotEntity slot = acquireAllocated();

    assertThatThrownBy(
            () ->
                disabled.claimProvisioning(
                    slot, new ProvisionRequest(new EngineTestSeedSpec(true))))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThatThrownBy(() -> disabled.claimSnapshotting(slot, true))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThatThrownBy(() -> disabled.claimRestoring(slot))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
    assertThatThrownBy(() -> release(disabled, slot.getSlotId(), TriggerSource.API))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));

    assertThat(slotStore.findById(slot.getSlotId())).isPresent();
  }

  @Test
  @DisplayName(
      "return bound-instance slot: locks the instance row before deletes (slot row -> instance row lock order)")
  void return_boundSlot_locksInstanceRow() {
    InstanceService instanceService = mock(InstanceService.class);
    when(instanceService.lockInstance("engine-test", "pg-1")).thenReturn(Optional.empty());
    SlotService locking =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            snapshotStore,
            SnapshotStoreProviders.empty(),
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            ServiceTestStubs.credentialGroupRepository(),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            mock(AgentRepository.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            mock(AuditQueryService.class),
            row -> driver);
    SlotEntity slot = acquireAllocated();
    slot.setInstanceName("pg-1");
    slotStore.save(slot);

    release(locking, slot.getSlotId(), TriggerSource.API);

    verify(instanceService).lockInstance("engine-test", "pg-1");
    assertThat(slotStore.findById(slot.getSlotId())).isEmpty();
  }

  @Test
  @DisplayName("return FAILED slot: dirty-resource WARN logged; non-FAILED return: not logged")
  void return_failedSlot_logsDirtyResourceWarn_onlyForFailed() {
    Logger serviceLogger = (Logger) LoggerFactory.getLogger(SlotService.class);
    ListAppender<ILoggingEvent> events = new ListAppender<>();
    events.start();
    serviceLogger.addAppender(events);
    try {
      String failedId = persistFailedSlot();
      release(failedId, TriggerSource.API);
      assertThat(events.list)
          .anySatisfy(
              e -> {
                assertThat(e.getLevel()).isEqualTo(Level.WARN);
                assertThat(e.getFormattedMessage()).contains("returning FAILED slot");
              });

      events.list.clear();
      SlotEntity provisioned = acquireAllocated();
      provisioned.setStatus(SlotStatus.PROVISIONED);
      slotStore.save(provisioned);
      release(provisioned.getSlotId(), TriggerSource.API);
      assertThat(events.list)
          .noneMatch(e -> e.getFormattedMessage().contains("returning FAILED slot"));
    } finally {
      serviceLogger.detachAppender(events);
    }
  }

  @Test
  @DisplayName("acquire timeoutSeconds=1 (lower bound): accepted, expiresAt = createdAt + 1s")
  void acquire_timeoutLowerBound_accepted() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);
    spec.setTimeoutSeconds(1);

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getExpiresAt()).isEqualTo(result.getCreatedAt().plusSeconds(1));
  }

  @Test
  @DisplayName("acquire timeoutSeconds=3600 (= max 1h, upper bound): accepted")
  void acquire_timeoutUpperBound_accepted() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-timeout", null);
    spec.setTimeoutSeconds(3600);

    SlotEntity result = acquire(new AcquireRequest(spec), OWNER_ID);

    assertThat(result.getExpiresAt()).isEqualTo(result.getCreatedAt().plusSeconds(3600));
  }

  private static CategoryEnablement disabledEnablement() {
    return new CategoryEnablement(
        new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "false"),
        LoopbackRepositories.categoryEnablementRepository());
  }

  @Test
  @DisplayName(
      "dataplane alive: alive = row exists and not transitional (the five transitional values are removed from the request, the existing subset is returned)")
  void findAliveSlotIds_existingNonTransitionalSubset() {
    slotStore.save(savedRow("kg-alive-allocated", SlotStatus.ALLOCATED));
    slotStore.save(savedRow("kg-alive-provisioned", SlotStatus.PROVISIONED));
    slotStore.save(savedRow("kg-alive-failed", SlotStatus.FAILED));
    Set<String> requested =
        new LinkedHashSet<>(
            List.of(
                "kg-alive-allocated",
                "kg-alive-provisioned",
                "kg-alive-failed",
                "kg-never-existed"));
    for (SlotStatus transitional : SlotService.transitionalStates()) {
      String id = "kg-alive-tr-" + transitional.name();
      slotStore.save(savedRow(id, transitional));
      requested.add(id);
    }

    Set<String> alive = service.findAliveSlotIds(requested);

    assertThat(alive)
        .containsExactlyInAnyOrder("kg-alive-allocated", "kg-alive-provisioned", "kg-alive-failed");
  }

  @Test
  @DisplayName(
      "dataplane alive: an empty input short-circuits to an empty set and does not query the repository")
  void findAliveSlotIds_emptyInputReturnsEmpty() {
    assertThat(service.findAliveSlotIds(List.of())).isEmpty();

    verify(slotStore, never()).findBySlotIdIn( any());

  }

  @Test
  @DisplayName(
      "markMissingResourceFailed: ALLOCATED/PROVISIONED flip to FAILED with one PROVISION/FAILURE"
          + " audit event each; transitional/FAILED/absent rows abandoned with no audit; eligible"
          + " set pinned to [ALLOCATED, PROVISIONED]")
  void markMissingResourceFailed_conditionalUpdate() {
    SlotEntity allocated = savedRow("slot-alloc", SlotStatus.ALLOCATED);
    SlotEntity provisioned = savedRow("slot-prov", SlotStatus.PROVISIONED);
    SlotEntity releasing = savedRow("slot-releasing", SlotStatus.RELEASING);
    releasing.setPrevStatus(SlotStatus.ALLOCATED);
    SlotEntity failed = savedRow("slot-failed", SlotStatus.FAILED);
    slotStore.save(allocated);
    slotStore.save(provisioned);
    slotStore.save(releasing);
    slotStore.save(failed);

    assertThat(service.markMissingResourceFailed("slot-alloc")).isTrue();
    assertThat(service.markMissingResourceFailed("slot-prov")).isTrue();
    assertThat(service.markMissingResourceFailed("slot-releasing"))
        .as("a transitional row (release in flight) is abandoned, not clobbered")
        .isFalse();
    assertThat(service.markMissingResourceFailed("slot-failed"))
        .as("an already-FAILED row is a 0-row no-op")
        .isFalse();
    assertThat(service.markMissingResourceFailed("slot-ghost"))
        .as("a vanished row is a 0-row no-op")
        .isFalse();

    assertThat(allocated.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(allocated.getPrevStatus()).isNull();
    assertThat(allocated.getStateChangedAt())
        .as("stateChangedAt is stamped (the sweeper stuck-row clock restarts from the flip)")
        .isNotNull();
    assertThat(provisioned.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(releasing.getStatus()).isEqualTo(SlotStatus.RELEASING);
    assertThat(releasing.getPrevStatus())
        .as("the abandoned transitional row is left untouched (prevStatus preserved)")
        .isEqualTo(SlotStatus.ALLOCATED);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Collection<SlotStatus>> eligibleCaptor =
        ArgumentCaptor.forClass(Collection.class);
    verify(slotStore)
        .markFailedIfStatusIn(eq("slot-alloc"), eligibleCaptor.capture(), any(Instant.class));
    assertThat(eligibleCaptor.getValue())
        .containsExactlyInAnyOrder(SlotStatus.ALLOCATED, SlotStatus.PROVISIONED);

    ArgumentCaptor<AuditEventRecord> auditCaptor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService, times(2)).record(auditCaptor.capture());
    assertThat(auditCaptor.getAllValues())
        .allSatisfy(
            event -> {
              assertThat(event.eventType()).isEqualTo(AuditEventType.PROVISION);
              assertThat(event.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
              assertThat(event.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
              assertThat(event.operator()).isEqualTo("system");
              assertThat(event.slotId()).isIn("slot-alloc", "slot-prov");
              assertThat(event.failureReason())
                  .isEqualTo("resource missing on the instance, reported by driver reconcile");
              assertThat(event.detailJson())
                  .contains(
                      "route-reconcile", "missing resource", "\"resultingStatus\":\"FAILED\"");
            });
  }

  @Test
  void markRevokedProvisioningFailed_handlesMissingFailedValidAndInvalidRows() {
    assertThat(service.markRevokedProvisioningFailed("missing")).isFalse();
    SlotEntity failed = savedRow("already-failed", SlotStatus.FAILED);
    slotStore.save(failed);
    assertThat(service.markRevokedProvisioningFailed("already-failed")).isTrue();

    SlotEntity releasing = savedRow("revoked-provisioning", SlotStatus.RELEASING);
    releasing.setPrevStatus(SlotStatus.PROVISIONING);
    slotStore.save(releasing);
    assertThat(service.markRevokedProvisioningFailed("revoked-provisioning")).isTrue();
    assertThat(releasing.getStatus()).isEqualTo(SlotStatus.FAILED);
    assertThat(releasing.getPrevStatus()).isNull();
    assertThat(releasing.getStateChangedAt()).isNotNull();

    SlotEntity wrongStatus = savedRow("wrong-status", SlotStatus.ALLOCATED);
    wrongStatus.setPrevStatus(SlotStatus.PROVISIONING);
    slotStore.save(wrongStatus);
    assertThatThrownBy(() -> service.markRevokedProvisioningFailed("wrong-status"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("status=ALLOCATED");

    SlotEntity wrongPrevious = savedRow("wrong-previous", SlotStatus.RELEASING);
    wrongPrevious.setPrevStatus(SlotStatus.ALLOCATED);
    slotStore.save(wrongPrevious);
    assertThatThrownBy(() -> service.markRevokedProvisioningFailed("wrong-previous"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("prevStatus=ALLOCATED");
  }

  private static SlotEntity savedRow(String slotId, SlotStatus status) {
    SlotEntity row = new SlotEntity();
    row.setSlotId(slotId);
    row.setStatus(status);
    return row;
  }

  private SlotEntity acquire(AcquireRequest request, String owner) {
    SlotEntity slot =
        service.assembleAndPersistAllocating(request, owner, null, PlacementIdentity.PLATFORM);
    try {
      AcquireResult out = service.driverAcquire(slot, null);

      service.persistAcquireWriteBack(slot.getSlotId(), out);
      SeedSpec seed = request.spec().seed();
      if (seed != null && !seed.isEmpty()) {
        service.driverProvisionAfterAcquire(slot, out);
      }
      return service.finalizeAcquire(
          slot.getSlotId(),
          out,
          seed != null && !seed.isEmpty(),
          null,
          System.currentTimeMillis(),
          PlacementIdentity.PLATFORM);
    } catch (RuntimeException e) {
      service.abortAcquire(slot, e, System.currentTimeMillis(), true);
      throw e;
    }
  }

  private void provision(SlotEntity slot, ProvisionRequest request) {
    long startMillis = System.currentTimeMillis();
    service.claimProvisioning(slot, request);
    SeedSpec seed = request == null ? null : request.spec();
    try {
      service.driverProvision(slot, seed);
    } catch (RuntimeException e) {
      service.failProvision(slot, seed, e, startMillis);
      throw e;
    }
    service.finalizeProvision(slot.getSlotId(), seed, startMillis);
  }

  private void release(SlotService svc, String slotId, TriggerSource triggerSource) {
    long startMillis = System.currentTimeMillis();
    SlotEntity slot = svc.lockSlotOrThrow(slotId);
    svc.claimRelease(slot);
    svc.closeRelayBridge(slotId, triggerSource);
    try {
      svc.driverDeprovision(slot);
    } catch (RuntimeException e) {
      svc.revertRelease(slotId, e, triggerSource, startMillis);
      throw e;
    }
    svc.finalizeRelease(slotId, triggerSource, startMillis);
  }

  private void release(String slotId, TriggerSource triggerSource) {
    release(service, slotId, triggerSource);
  }

  private SlotEntity acquireAllocated() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("alloc-1");
    slot.setCategory("engine-test");
    slot.setOwner(OWNER_ID);
    slot.setResourceName("idx-alloc");
    slot.setSpec(new EngineTestSlotSpec("idx-alloc", null));
    slot.setConnection(new EngineTestConnection());
    slot.setStatus(SlotStatus.ALLOCATED);
    slot.setCreatedAt(Instant.now());
    slotStore.save(slot);
    return slot;
  }

  private String persistFailedSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("failed-1");
    slot.setCategory("engine-test");
    slot.setOwner(OWNER_ID);
    slot.setResourceName("idx-dirty");
    slot.setSpec(new EngineTestSlotSpec("idx-dirty", null));
    slot.setStatus(SlotStatus.FAILED);
    slot.setCreatedAt(Instant.now());
    slotStore.save(slot);
    return slot.getSlotId();
  }
}
