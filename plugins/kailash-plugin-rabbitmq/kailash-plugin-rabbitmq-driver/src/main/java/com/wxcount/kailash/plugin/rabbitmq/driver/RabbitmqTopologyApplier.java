/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqConnection;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

public class RabbitmqTopologyApplier {

  public static RabbitmqTopology topologyOf(RabbitmqSeedPayload seed) {
    return new RabbitmqTopology(
        seed.exchanges().stream()
            .map(
                e ->
                    new RabbitmqTopology.ExchangeDecl(
                        e.name(), e.type(), e.durable(), false, false, e.arguments()))
            .toList(),
        seed.queues().stream()
            .map(
                q ->
                    new RabbitmqTopology.QueueDecl(
                        q.name(), q.durable(), q.exclusive(), q.autoDelete(), q.arguments()))
            .toList(),
        seed.bindings().stream()
            .map(
                b ->
                    new RabbitmqTopology.BindingDecl(
                        b.source(), b.destination(), b.routingKey(), b.arguments()))
            .toList());
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "rabbitmq-client has a wide checked-exception surface; the uniform Exception surface is caught by callers and wrapped as PROVISION_FAILED/RESTORE_FAILED")
  public void apply(SeedRequest req, RabbitmqTopology topology) throws Exception {
    ConnectionFactory factory = new ConnectionFactory();
    RabbitmqConnection slotConnection = (RabbitmqConnection) req.connection();

    factory.setUri(slotConnection.deriveUrls(null).get("amqp"));

    factory.setUsername(req.slotCredentials().username());
    factory.setPassword(req.slotCredentials().password());
    try (Connection connection = factory.newConnection();
        Channel channel = connection.createChannel()) {
      for (RabbitmqTopology.ExchangeDecl e : topology.exchanges()) {
        channel.exchangeDeclare(
            e.name(), e.type(), e.durable(), e.autoDelete(), e.internal(), e.arguments());
      }
      for (RabbitmqTopology.QueueDecl q : topology.queues()) {
        channel.queueDeclare(q.name(), q.durable(), q.exclusive(), q.autoDelete(), q.arguments());
      }
      for (RabbitmqTopology.BindingDecl b : topology.bindings()) {
        channel.queueBind(b.destination(), b.source(), b.routingKey(), b.arguments());
      }
    }
  }
}
