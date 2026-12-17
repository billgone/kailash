/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.rabbitmq.http.client.Client;
import com.rabbitmq.http.client.HttpClientException;
import com.rabbitmq.http.client.HttpServerException;
import com.rabbitmq.http.client.domain.BindingInfo;
import com.rabbitmq.http.client.domain.DestinationType;
import com.rabbitmq.http.client.domain.ExchangeInfo;
import com.rabbitmq.http.client.domain.QueueInfo;
import com.rabbitmq.http.client.domain.UserPermissions;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RabbitmqAdminTest {

  private static final String MGMT_URL = "http://ut-rabbitmq:15672";
  private static final SlotCredentials ADMIN = new SlotCredentials("admin", "adminpass", null);
  private static final String VHOST = "kg-aaaabbbb";

  private Client client;
  private RabbitmqAdmin admin;

  @BeforeEach
  void setUp() {
    client = mock(Client.class);
    admin = new RabbitmqAdmin(client, MGMT_URL, ADMIN);
  }

  @Test
  void prodConstructor_missingManagementUrl_failsFast() {
    InstanceHandle handle =
        new InstanceHandle("it", "rabbitmq", null, "amqp://ut:5672", null, ADMIN, Map.of());
    assertThatThrownBy(() -> new RabbitmqAdmin(handle))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("managementUrl");
  }

  @Test
  void listDeclaredExchanges_filtersBuiltins() {
    when(client.getExchanges(VHOST))
        .thenReturn(
            List.of(
                exchangeInfo("", "direct", true),
                exchangeInfo("amq.direct", "direct", true),
                exchangeInfo("amq.topic", "topic", true),
                exchangeInfo("ex1", "topic", true)));

    List<RabbitmqTopology.ExchangeDecl> result = admin.listDeclaredExchanges(VHOST);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).name()).isEqualTo("ex1");
    assertThat(result.get(0).type()).isEqualTo("topic");
    assertThat(result.get(0).durable()).isTrue();
  }

  @Test
  void listDeclaredExchanges_mapsPropertyBitsAndArguments() {
    ExchangeInfo autoDeleteInternal =
        new ExchangeInfo("fanout", true, true, true, Map.of("x-arg", 1));
    autoDeleteInternal.setName("ex1");
    when(client.getExchanges(VHOST)).thenReturn(List.of(autoDeleteInternal));

    List<RabbitmqTopology.ExchangeDecl> result = admin.listDeclaredExchanges(VHOST);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).autoDelete())
        .as("auto_delete property bit must be carried from ExchangeInfo")
        .isTrue();
    assertThat(result.get(0).internal())
        .as("internal property bit must be carried from ExchangeInfo")
        .isTrue();
    assertThat(result.get(0).arguments()).isEqualTo(Map.of("x-arg", 1));
  }

  @Test
  void listDeclaredQueues_mapsAllFields() {
    QueueInfo q = new QueueInfo(true, false, false, Map.of("x-max-length", 100));
    q.setName("q1");
    when(client.getQueues(VHOST)).thenReturn(List.of(q));

    List<RabbitmqTopology.QueueDecl> result = admin.listDeclaredQueues(VHOST);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).name()).isEqualTo("q1");
    assertThat(result.get(0).durable()).isTrue();
    assertThat(result.get(0).arguments()).isEqualTo(Map.of("x-max-length", 100));
  }

  @Test
  void listDeclaredBindings_filtersBuiltinsAndExchangeDestination() {
    when(client.getBindings(VHOST))
        .thenReturn(
            List.of(
                bindingInfo("", "q1", DestinationType.QUEUE),
                bindingInfo("amq.direct", "q1", DestinationType.QUEUE),
                bindingInfo("ex1", "ex2", DestinationType.EXCHANGE),
                bindingInfo("ex1", "q1", DestinationType.QUEUE)));

    List<RabbitmqTopology.BindingDecl> result = admin.listDeclaredBindings(VHOST);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).source()).isEqualTo("ex1");
    assertThat(result.get(0).destination()).isEqualTo("q1");
  }

  @Test
  void prodConstructor_trailingSlashManagementUrl_constructs() {
    InstanceHandle handle =
        new InstanceHandle(
            "it", "rabbitmq", null, "amqp://ut:5672", "http://ut-rabbitmq:15672/", ADMIN, Map.of());
    assertDoesNotThrow(() -> new RabbitmqAdmin(handle));
  }

  @Test
  void seamConstructor_allSlashManagementUrl_failsFast() {
    assertThatThrownBy(() -> new RabbitmqAdmin(client, "///", ADMIN))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("managementUrl must not be blank");
  }

  @Test
  void deleteVhostIfExists_tolerates404() {
    doThrow(new HttpClientException(404, "Not Found")).when(client).deleteVhost(VHOST);
    admin.deleteVhostIfExists(VHOST);

    verify(client).deleteVhost(VHOST);
  }

  @Test
  void deleteIfExists_httpServerExceptionPassesThrough() {
    doThrow(new HttpServerException(500, "boom")).when(client).deleteVhost("other");
    assertThatThrownBy(() -> admin.deleteVhostIfExists("other"))
        .isInstanceOf(HttpServerException.class);

    doThrow(new HttpServerException(503, "unavailable")).when(client).deleteUser("ku_other");
    assertThatThrownBy(() -> admin.deleteUserIfExists("ku_other"))
        .isInstanceOf(HttpServerException.class);
  }

  @Test
  void deleteUserIfExists_tolerates404() {
    doThrow(new HttpClientException(404, "Not Found")).when(client).deleteUser("ku_aaaabbbb");
    admin.deleteUserIfExists("ku_aaaabbbb");

    verify(client).deleteUser("ku_aaaabbbb");
  }

  @Test
  void grantFullPermissions_delegatesWithFull() {
    admin.grantFullPermissions(VHOST, "ku_aaaabbbb");

    ArgumentCaptor<UserPermissions> captor = ArgumentCaptor.forClass(UserPermissions.class);
    verify(client).updatePermissions(eq(VHOST), eq("ku_aaaabbbb"), captor.capture());
    assertThat(captor.getValue()).isSameAs(UserPermissions.FULL);
  }

  @Test
  void vhostExists_reflectsClientProbe() {
    when(client.getVhost(VHOST)).thenReturn(new com.rabbitmq.http.client.domain.VhostInfo());
    assertThat(admin.vhostExists(VHOST)).isTrue();

    when(client.getVhost(VHOST)).thenReturn(null);
    assertThat(admin.vhostExists(VHOST)).isFalse();
  }

  @Test
  void userExists_reflectsClientProbe() {
    when(client.getUser("ku_aaaabbbb"))
        .thenReturn(
            new com.rabbitmq.http.client.domain.UserInfo("ku_aaaabbbb", "pw", "", List.of()));
    assertThat(admin.userExists("ku_aaaabbbb")).isTrue();

    when(client.getUser("ku_aaaabbbb")).thenReturn(null);
    assertThat(admin.userExists("ku_aaaabbbb")).isFalse();
  }

  @Test
  void createVhost_delegates() {
    admin.createVhost(VHOST);

    verify(client).createVhost(VHOST);
  }

  @Test
  void createUser_delegatesWithEmptyTags() {
    admin.createUser("ku_aaaabbbb", "pw".toCharArray());

    ArgumentCaptor<List<String>> tags = ArgumentCaptor.forClass(List.class);
    verify(client).createUser(eq("ku_aaaabbbb"), eq("pw".toCharArray()), tags.capture());
    assertThat(tags.getValue()).isEmpty();
  }

  @Test
  void prodConstructor_malformedManagementUrl_failsFast() {
    InstanceHandle handle =
        new InstanceHandle(
            "it", "rabbitmq", null, "amqp://ut:5672", "ht tp://bad url", ADMIN, Map.of());

    assertThatThrownBy(() -> new RabbitmqAdmin(handle))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid rabbitmq management url");
  }

  @Test
  void vhostUp_reflectsClientProbe() {
    when(client.getVhost(VHOST)).thenReturn(new com.rabbitmq.http.client.domain.VhostInfo());
    assertThat(admin.vhostUp(VHOST)).isTrue();

    when(client.getVhost(VHOST)).thenReturn(null);
    assertThat(admin.vhostUp(VHOST)).isFalse();
  }

  @Test
  void checkHealthy_delegates() {
    admin.checkHealthy();

    verify(client).getOverview();

    verify(client, never()).healthCheckVirtualHosts();

  }

  @Test
  void listQueueDetails_passesThrough() {
    QueueInfo q = new QueueInfo(true, false, false, Map.of());
    q.setName("q1");
    when(client.getQueues(VHOST)).thenReturn(List.of(q));

    assertThat(admin.listQueueDetails(VHOST)).containsExactly(q);
  }

  @Test
  void deleteQueueAndExchange_delegate() {
    admin.deleteQueue(VHOST, "q1");
    admin.deleteExchange(VHOST, "ex1");

    verify(client).deleteQueue(VHOST, "q1");
    verify(client).deleteExchange(VHOST, "ex1");
  }

  private static ExchangeInfo exchangeInfo(String name, String type, boolean durable) {
    ExchangeInfo info = new ExchangeInfo(type, durable, false, false, Map.of());
    info.setName(name);
    return info;
  }

  private static BindingInfo bindingInfo(String source, String destination, DestinationType type) {
    BindingInfo info = new BindingInfo();
    info.setSource(source);
    info.setDestination(destination);
    info.setDestinationType(type);
    info.setRoutingKey("k");
    info.setArguments(Map.of());
    return info;
  }
}
