/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentInstanceDeclarationValidatorTest {

  @Test
  void driverPresent_invokesDeclarationValidation() {
    AgentInstanceProperties properties = mock(AgentInstanceProperties.class);
    AgentInstanceProperties.Instance instance = mock(AgentInstanceProperties.Instance.class);
    when(properties.getInstances()).thenReturn(List.of(instance));
    when(instance.getCategory()).thenReturn("minio");
    when(instance.getName()).thenReturn("minio-1");
    AgentDriverRegistry registry = mock(AgentDriverRegistry.class);
    SlotDriver driver = mock(SlotDriver.class);
    when(registry.tryGet("minio")).thenReturn(Optional.of(driver));
    LocalAgentInstanceCatalog catalog = mock(LocalAgentInstanceCatalog.class);
    InstanceHandle handle = mock(InstanceHandle.class);
    when(catalog.require("minio", "minio-1")).thenReturn(handle);

    AgentInstanceDeclarationValidator.validateDeclarations(properties, registry, catalog);

    verify(driver).validateInstanceDeclaration(handle);
  }

  @Test
  void driverPresent_validationFailurePropagates() {
    AgentInstanceProperties properties = mock(AgentInstanceProperties.class);
    AgentInstanceProperties.Instance instance = mock(AgentInstanceProperties.Instance.class);
    when(properties.getInstances()).thenReturn(List.of(instance));
    when(instance.getCategory()).thenReturn("minio");
    when(instance.getName()).thenReturn("minio-1");
    AgentDriverRegistry registry = mock(AgentDriverRegistry.class);
    SlotDriver driver = mock(SlotDriver.class);
    when(registry.tryGet("minio")).thenReturn(Optional.of(driver));
    LocalAgentInstanceCatalog catalog = mock(LocalAgentInstanceCatalog.class);
    InstanceHandle handle = mock(InstanceHandle.class);
    when(catalog.require("minio", "minio-1")).thenReturn(handle);
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "invalid endpoint"))
        .when(driver)
        .validateInstanceDeclaration(handle);

    assertThatThrownBy(
            () ->
                AgentInstanceDeclarationValidator.validateDeclarations(
                    properties, registry, catalog))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid endpoint");
  }

  @Test
  void driverMissing_skipsValidation() {
    AgentInstanceProperties properties = mock(AgentInstanceProperties.class);
    AgentInstanceProperties.Instance instance = mock(AgentInstanceProperties.Instance.class);
    when(properties.getInstances()).thenReturn(List.of(instance));
    when(instance.getCategory()).thenReturn("unknown");
    AgentDriverRegistry registry = mock(AgentDriverRegistry.class);
    when(registry.tryGet("unknown")).thenReturn(Optional.empty());
    LocalAgentInstanceCatalog catalog = mock(LocalAgentInstanceCatalog.class);

    AgentInstanceDeclarationValidator.validateDeclarations(properties, registry, catalog);

    verifyNoInteractions(catalog);
  }
}
