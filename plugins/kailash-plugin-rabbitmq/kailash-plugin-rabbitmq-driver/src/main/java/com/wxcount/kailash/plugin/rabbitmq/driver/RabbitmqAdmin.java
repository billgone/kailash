/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.rabbitmq.http.client.Client;
import com.rabbitmq.http.client.ClientParameters;
import com.rabbitmq.http.client.HttpClientException;
import com.rabbitmq.http.client.JdkHttpClientHttpLayer;
import com.rabbitmq.http.client.domain.DestinationType;
import com.rabbitmq.http.client.domain.QueueInfo;
import com.rabbitmq.http.client.domain.UserPermissions;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

public class RabbitmqAdmin {

  private final Client client;
  private final String managementUrl;
  private final SlotCredentials adminCredentials;

  public RabbitmqAdmin(InstanceHandle handle) {
    this.managementUrl = normalizeManagementUrl(requireManagementUrl(handle));
    this.adminCredentials = handle.adminCredentials();
    try {
      this.client =
          new Client(
              new ClientParameters()
                  .url(managementUrl + "/api/")
                  .username(adminCredentials.username())
                  .password(adminCredentials.password())

                  .httpLayerFactory(
                      JdkHttpClientHttpLayer.configure()
                          .clientBuilderConsumer(b -> b.connectTimeout(Duration.ofSeconds(5)))

                          .requestBuilderConsumer(
                              b -> {
                                b.timeout(Duration.ofSeconds(10));
                                b.header(
                                    "Authorization",
                                    JdkHttpClientHttpLayer.authorization(
                                        adminCredentials.username(), adminCredentials.password()));
                              })
                          .create()));
    } catch (java.net.MalformedURLException
        | java.net.URISyntaxException
        | IllegalArgumentException e) {

      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "invalid rabbitmq management url: " + managementUrl + " (instance=" + handle.name() + ")",
          e);
    }
  }

  public RabbitmqAdmin(Client client, String managementUrl, SlotCredentials adminCredentials) {
    this.client = client;
    this.managementUrl = normalizeManagementUrl(managementUrl);
    this.adminCredentials = adminCredentials;
  }

  private static String requireManagementUrl(InstanceHandle handle) {
    String url = handle.managementUrl();
    if (url == null || url.isBlank()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "rabbitmq instance "
              + handle.name()
              + " has no managementUrl registered (rabbitmq is a dual-endpoint category:"
              + " endpoint=amqp dial address, managementUrl=http management API)");
    }
    return url;
  }

  private static String normalizeManagementUrl(String url) {
    Objects.requireNonNull(url, "managementUrl");
    String normalized = url.replaceAll("/+$", "");
    if (normalized.isEmpty()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "managementUrl must not be blank: '" + url + "'");
    }
    return normalized;
  }

  public boolean vhostExists(String vhost) {
    return client.getVhost(vhost) != null;
  }

  public boolean userExists(String username) {
    return client.getUser(username) != null;
  }

  public void createVhost(String vhost) {
    client.createVhost(vhost);
  }

  public void deleteVhostIfExists(String vhost) {
    try {
      client.deleteVhost(vhost);
    } catch (HttpClientException e) {
      if (e.status() != 404) {
        throw e;
      }
    }
  }

  public void createUser(String username, char[] password) {
    client.createUser(username, password, List.of());
  }

  public void deleteUserIfExists(String username) {
    try {
      client.deleteUser(username);
    } catch (HttpClientException e) {
      if (e.status() != 404) {
        throw e;
      }
    }
  }

  public void grantFullPermissions(String vhost, String username) {
    client.updatePermissions(vhost, username, UserPermissions.FULL);
  }

  public List<RabbitmqTopology.ExchangeDecl> listDeclaredExchanges(String vhost) {
    return client.getExchanges(vhost).stream()
        .filter(
            e -> e.getName() != null && !e.getName().isEmpty() && !e.getName().startsWith("amq."))
        .map(
            e ->
                new RabbitmqTopology.ExchangeDecl(
                    e.getName(),
                    e.getType(),
                    e.isDurable(),
                    e.isAutoDelete(),
                    e.isInternal(),
                    e.getArguments()))
        .toList();
  }

  public List<RabbitmqTopology.QueueDecl> listDeclaredQueues(String vhost) {
    return client.getQueues(vhost).stream()
        .map(
            q ->
                new RabbitmqTopology.QueueDecl(
                    q.getName(),
                    q.isDurable(),
                    q.isExclusive(),
                    q.isAutoDelete(),
                    q.getArguments()))
        .toList();
  }

  public List<RabbitmqTopology.BindingDecl> listDeclaredBindings(String vhost) {
    return client.getBindings(vhost).stream()
        .filter(b -> b.getDestinationType() == DestinationType.QUEUE)
        .filter(
            b ->
                b.getSource() != null
                    && !b.getSource().isEmpty()
                    && !b.getSource().startsWith("amq."))
        .map(
            b ->
                new RabbitmqTopology.BindingDecl(
                    b.getSource(), b.getDestination(), b.getRoutingKey(), b.getArguments()))
        .toList();
  }

  public List<QueueInfo> listQueueDetails(String vhost) {
    return client.getQueues(vhost);
  }

  public void deleteQueue(String vhost, String name) {
    client.deleteQueue(vhost, name);
  }

  public void deleteExchange(String vhost, String name) {
    client.deleteExchange(vhost, name);
  }

  public boolean vhostUp(String vhost) {
    return vhostExists(vhost);
  }

  public void checkHealthy() {
    client.getOverview();
  }
}
