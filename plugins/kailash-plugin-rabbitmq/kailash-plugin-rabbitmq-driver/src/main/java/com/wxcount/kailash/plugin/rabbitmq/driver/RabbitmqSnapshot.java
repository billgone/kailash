/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import java.util.List;

public record RabbitmqSnapshot(
    String slotId,
    String instanceName,
    String vhost,
    List<RabbitmqTopology.ExchangeDecl> exchanges,
    List<RabbitmqTopology.QueueDecl> queues,
    List<RabbitmqTopology.BindingDecl> bindings) {}
