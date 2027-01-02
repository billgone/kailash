/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContractClosureTest {

  @Test
  void shellSpec_fieldsAreClosed_noContentTypeSlots() {
    Set<String> allowed =
        Set.of(
            "suffix",
            "precreateResource",
            "requestedCredentials",
            "version",
            "createSchemaPrivilege",
            "proxyPort");
    Set<String> actual =
        Arrays.stream(ShellSpec.class.getRecordComponents())
            .map(java.lang.reflect.RecordComponent::getName)
            .collect(Collectors.toSet());
    assertThat(actual)
        .as(
            "ShellSpec field set is fixed — new fields require security review and updating this"
                + " assertion")
        .isEqualTo(allowed);

    long stringFields =
        Arrays.stream(ShellSpec.class.getRecordComponents())
            .filter(c -> c.getType() == String.class)
            .count();
    assertThat(stringFields).isEqualTo(2);
  }

  @Test
  void seedRequest_instanceFieldOnlyReachesDriver() {

    Set<String> allowed =
        Set.of(
            "slotId",
            "resourceName",
            "slotCredentials",
            "connection",
            "instance",
            "tenantId",
            "poolResourceId",
            "poolGeneration",
            "poolAttempt",
            "requestId",
            "operationId",
            "agentId");
    Set<String> actual =
        Arrays.stream(SeedRequest.class.getRecordComponents())
            .map(java.lang.reflect.RecordComponent::getName)
            .collect(Collectors.toSet());
    assertThat(actual).isEqualTo(allowed);

    assertThat(
            Arrays.stream(SeedRequest.class.getRecordComponents())
                .anyMatch(c -> c.getType().getSimpleName().equals("ResourceConnection")))
        .isTrue();
    assertThat(
            Arrays.stream(SeedRequest.class.getRecordComponents())
                .anyMatch(c -> c.getType().getSimpleName().equals("InstanceHandle")))
        .isTrue();
  }

  @Test
  void shellRequest_carriesInstanceHandle_adminEntryOnlyHere() {

    Set<String> allowed =
        Set.of(
            "slotId",
            "resourceName",
            "slotUsername",
            "spec",
            "instance",
            "consumerSpec",
            "tenantId",
            "credentialGroupId",
            "poolAction",
            "poolResourceId",
            "poolGeneration",
            "poolAttempt",
            "poolNextSchema",
            "poolNextRole",
            "poolNextPassword",
            "poolPrepareEndpoint",
            "poolPreparePoolEndpoint",
            "requestId",
            "operationId",
            "agentId",
            "poolWorker");
    Set<String> actual =
        Arrays.stream(ShellRequest.class.getRecordComponents())
            .map(java.lang.reflect.RecordComponent::getName)
            .collect(Collectors.toSet());
    assertThat(actual).isEqualTo(allowed);
    assertThat(
            Arrays.stream(ShellRequest.class.getRecordComponents())
                .anyMatch(c -> c.getType().getSimpleName().equals("InstanceHandle")))
        .isTrue();

    assertThat(
            Arrays.stream(ShellRequest.class.getRecordComponents())
                .anyMatch(c -> c.getType().getSimpleName().equals("SlotCredentials")))
        .isFalse();
  }
}
