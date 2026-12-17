/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer-content carrier for a RabbitMQ slot (produced by the engine translating {@link
 * RabbitmqSlotSpec}) — topology declarations are executed by the slot user over AMQP inside this
 * vhost (the AMQP protocol can by nature only operate within its own vhost), so the management
 * plane and admin credentials are unreachable at the type level.
 */
@JsonTypeName("rabbitmq")
public record RabbitmqSeedPayload(
    List<RabbitmqSeedSpec.ExchangeDecl> exchanges,
    List<RabbitmqSeedSpec.QueueDecl> queues,
    List<RabbitmqSeedSpec.BindingDecl> bindings)
    implements SeedPayload {}
