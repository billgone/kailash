/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshot;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotJson;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotLimits;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotPrometheus;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotValidator;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class AgentMetricsSnapshotDecoder {

  private final ObjectMapper objectMapper;
  private final AgentMetricsProperties properties;

  public AgentMetricsSnapshotDecoder(ObjectMapper objectMapper, AgentMetricsProperties properties) {
    this.objectMapper = objectMapper;
    this.properties = properties;
  }

  public DecodedSnapshot decode(Object rpcResult, String agentId) {
    if (rpcResult == null) {
      throw badArgument(agentId, "metrics snapshot result must not be null");
    }
    int wireBytes = objectMapper.writeValueAsBytes(rpcResult).length;
    if (wireBytes > properties.getMaxSnapshotBytes()) {
      throw badArgument(
          agentId,
          "metrics snapshot re-encoded size "
              + wireBytes
              + " bytes exceeds the configured limit of "
              + properties.getMaxSnapshotBytes()
              + " bytes");
    }
    MetricsSnapshot snapshot = MetricsSnapshotJson.read(objectMapper.valueToTree(rpcResult));
    MetricsSnapshotValidator.validate(
        snapshot,
        new MetricsSnapshotLimits(
            properties.getMaxSnapshotFamilies(), properties.getMaxSnapshotPoints()));
    List<MetricSnapshot> families;
    try {
      families = MetricsSnapshotPrometheus.toPrometheus(snapshot, agentId);
    } catch (RuntimeException exception) {

      throw badArgument(
          agentId,
          "metrics snapshot rejected by the Prometheus data model: " + exception.getMessage());
    }
    return new DecodedSnapshot(families, snapshot.families().size());
  }

  public record DecodedSnapshot(List<MetricSnapshot> families, int wireFamilyCount) {}

  private static BadRequestException badArgument(String agentId, String message) {
    return new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "invalid metrics snapshot from agent " + agentId + ": " + message);
  }
}
