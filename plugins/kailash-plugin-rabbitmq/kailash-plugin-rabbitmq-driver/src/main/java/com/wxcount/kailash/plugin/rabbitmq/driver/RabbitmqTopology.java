/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import java.util.List;
import java.util.Map;

public record RabbitmqTopology(
    List<ExchangeDecl> exchanges, List<QueueDecl> queues, List<BindingDecl> bindings) {

  public RabbitmqTopology {
    exchanges = exchanges == null ? List.of() : List.copyOf(exchanges);
    queues = queues == null ? List.of() : List.copyOf(queues);
    bindings = bindings == null ? List.of() : List.copyOf(bindings);
  }

  public record ExchangeDecl(
      @JsonProperty("name") String name,
      @JsonProperty("type") String type,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("autoDelete") boolean autoDelete,
      @JsonProperty("internal") boolean internal,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public ExchangeDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  public record QueueDecl(
      @JsonProperty("name") String name,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("exclusive") boolean exclusive,
      @JsonProperty("autoDelete") boolean autoDelete,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public QueueDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  public record BindingDecl(
      @JsonProperty("source") String source,
      @JsonProperty("destination") String destination,
      @JsonProperty("routingKey") String routingKey,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public BindingDecl {
      routingKey = routingKey == null ? "" : routingKey;
      arguments = normalizeArguments(arguments);
    }
  }

  private static Map<String, Object> normalizeArguments(Map<String, Object> arguments) {
    if (arguments == null) {
      return Map.of();
    }
    for (Map.Entry<String, Object> entry : arguments.entrySet()) {
      if (entry.getValue() == null) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT,
            "arguments must not contain null values: key=" + entry.getKey());
      }
    }
    return Map.copyOf(arguments);
  }
}
