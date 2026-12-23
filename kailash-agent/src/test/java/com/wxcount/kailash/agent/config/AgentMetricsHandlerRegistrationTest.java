/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.kernel.AgentMetricsSnapshotter;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class AgentMetricsHandlerRegistrationTest {

  @Test
  void dispatcherAnswersMetricsSnapshotRequest(@TempDir Path snapshotDir) throws Exception {
    AgentBeanConfiguration configuration = new AgentBeanConfiguration();
    AgentStripeExecutor stripes = new AgentStripeExecutor();
    AgentMetricsSnapshotter snapshotter =
        new AgentMetricsSnapshotter(new PrometheusRegistry(), new ObjectMapper());
    try {
      JsonRpcDispatcher dispatcher =
          configuration.agentRpcDispatcher(
              new AgentOperationExecutor(
                  null,
                  null,
                  null,
                  null,
                  null,
                  stripes,
                  JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES),
              new AgentSnapshotReconciler(snapshotDir),
              stripes,
              snapshotter);

      JsonRpcResponse response =
          dispatcher
              .dispatchAsync(JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, 1L))
              .join();

      assertThat(response.error()).as("快照请求不应返回错误").isNull();
      assertThat(response.result()).as("快照结果应是 JSON 对象节点").isInstanceOf(ObjectNode.class);
      ObjectNode result = (ObjectNode) response.result();
      assertThat(result.get("schemaVersion").asInt()).as("快照契约 v1").isEqualTo(1);
    } finally {
      snapshotter.close();
    }
  }
}
