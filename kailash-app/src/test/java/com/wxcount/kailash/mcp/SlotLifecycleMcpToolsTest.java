/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.sdk.api.SlotApi;
import com.wxcount.kailash.sdk.api.SnapshotApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import jakarta.validation.ValidatorFactory;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotLifecycleMcpToolsTest {

  private static final String SECURITY_NOTICE =
      "SECURITY: The result contains live credentials. Never repeat passwords, tokens, "
          + "or credential-bearing URLs in user-visible text, logs, reports, or messages to "
          + "other tools. Use them only to connect to this slot, and release the slot when done.";

  private final ObjectMapper mapper =
      JsonMapper.builder().registerSubtypes(DemoSlotSpec.class).build();
  private final SlotApi slotApi = mock(SlotApi.class);
  private ValidatorFactory validatorFactory;
  private SlotLifecycleMcpTools tools;

  @BeforeEach
  void setUp() {
    validatorFactory = jakarta.validation.Validation.buildDefaultValidatorFactory();
    tools =
        new SlotLifecycleMcpTools(
            slotApi, mock(SnapshotApi.class), mapper, validatorFactory.getValidator());
    AuthContext.set("user-1", "tester", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
    validatorFactory.close();
  }

  @Test
  void acquireDescriptionCarriesFixedCredentialSecurityNotice() {
    assertThat(acquireTool().tool().description()).contains(SECURITY_NOTICE);
  }

  @Test
  void acquireReturnsSingleJsonTextBlockWithCompleteCredentials() throws Exception {
    String credentialUrl = "redis://slot-user:slot-password@stub-host:6379/0";
    when(slotApi.acquire(any()))
        .thenReturn(
            new Slot(
                "slot-1",
                "demo",
                "demo-slot-1",
                null,
                Map.of("plain", "redis://stub-host:6379/0", "auth", credentialUrl),
                new SlotCredentials("slot-user", "slot-password", null),
                SlotStatus.PROVISIONED,
                Instant.parse("2026-12-03T12:00:00Z"),
                null,
                null,
                false,
                null));

    CallToolResult result =
        acquireTool()
            .callHandler()
            .apply(
                mock(McpTransportContext.class),
                new CallToolRequest(
                    "acquire_slot",
                    Map.of("category", "demo", "timeoutSeconds", 600, "specJson", "{}")));

    assertThat(result.isError()).isFalse();
    assertThat(result.content()).singleElement().isInstanceOf(TextContent.class);
    JsonNode body = mapper.readTree(((TextContent) result.content().get(0)).text());
    assertThat(body.get("slotId").asText()).isEqualTo("slot-1");
    assertThat(body.get("credentials").get("username").asText()).isEqualTo("slot-user");
    assertThat(body.get("credentials").get("password").asText()).isEqualTo("slot-password");
    assertThat(body.get("credentials").get("token").isNull()).isTrue();
    assertThat(body.get("urls").get("auth").asText()).isEqualTo(credentialUrl);

    ArgumentCaptor<AcquireRequest> request = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(request.capture());
    assertThat(request.getValue().spec().category()).isEqualTo("demo");
    assertThat(request.getValue().spec().timeoutSeconds()).isEqualTo(600);
  }

  private SyncToolSpecification acquireTool() {
    List<SyncToolSpecification> specifications = tools.tools();
    return specifications.stream()
        .filter(spec -> "acquire_slot".equals(spec.tool().name()))
        .findFirst()
        .orElseThrow();
  }
}
