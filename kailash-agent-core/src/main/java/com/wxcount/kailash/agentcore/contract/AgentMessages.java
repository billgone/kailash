/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SuppressWarnings("PMD.MissingStaticMethodInNonInstantiatableClass")
public final class AgentMessages {

  private AgentMessages() {}

  public record RegisterRequest(
      @NotBlank
          @Pattern(
              regexp = ProductVersion.WIRE_PATTERN,
              message = "agentVersion must be major.minor.patch without leading zeros, e.g. 0.11.7")
          String agentVersion,
      @NotEmpty @Valid List<AgentInstanceSpec> instances) {

    public record AgentInstanceSpec(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 64) String category,
        @Size(max = 32) String version,
        @NotBlank @Size(max = 1024) String endpoint,
        @Size(max = 1024) String managementUrl,
        @NotNull @Min(1) Integer capacity,
        @Size(max = 64) String site,
        Double weight,
        List<String> supportedVersions) {}
  }

  public record RegisterResponse(@NotBlank String engineVersion, long heartbeatIntervalSeconds) {}

  public record HeartbeatRequest(@NotEmpty @Valid List<AgentInstanceHealth> instances) {

    public record AgentInstanceHealth(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 64) String category,
        @NotNull Boolean healthy,
        Set<String> discoveredContexts,
        Map<String, Long> gauges,
        String detail) {}
  }

  public record OperationView(
      String id, String slotId, String op, String instanceName, String payload) {}

  public record ResultRequest(@NotBlank String status, String result) {}

  public record OpReport(String operationId, String state, String outcome, String result) {}
}
