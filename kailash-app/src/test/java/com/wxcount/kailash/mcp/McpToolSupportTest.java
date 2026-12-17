/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class McpToolSupportTest {

  private McpTransportContext context;

  @BeforeEach
  void setUp() {
    context = mock(McpTransportContext.class);

    AuthContext.set("user-1", "tester", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void unexpectedException_maskedToFixedText() {
    CallToolResult result =
        McpToolSupport.invoke(
            context,
            () -> {
              throw new IllegalStateException("/data/snapshots/x.snap locked");
            });

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();

    assertThat(text).isEqualTo("ERROR internal: unexpected failure, see server log");
    assertThat(text).doesNotContain("IllegalStateException");
    assertThat(text).doesNotContain("/data/snapshots");
    assertThat(text).doesNotContain("locked");
  }

  @Test
  void baseException_keepsErrorCodeContract() {
    CallToolResult result =
        McpToolSupport.invoke(
            context,
            () -> {
              throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED, "token expired");
            });

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();

    assertThat(text).isEqualTo("ERROR AUTH-1001 (kailash.auth.unauthenticated): token expired");
  }

  @Test
  void identityPropagatedFromTransportContextWhenThreadLocalEmpty() {

    AuthContext.clear();
    CurrentUser user = new CurrentUser("u-77", "mcp-caller", UserRole.USER, "tenant-9");
    when(context.get(McpToolSupport.CONTEXT_KEY)).thenReturn(user);
    AtomicReference<CurrentUser> seen = new AtomicReference<>();

    McpToolSupport.invoke(
        context,
        () -> {
          seen.set(AuthContext.get());
          return CallToolResult.builder().build();
        });

    assertThat(seen.get()).isEqualTo(user);

    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  void missingIdentityInContextYieldsUnauthenticated() {

    AuthContext.clear();
    when(context.get(McpToolSupport.CONTEXT_KEY)).thenReturn(null);
    AtomicBoolean executed = new AtomicBoolean(false);

    CallToolResult result =
        McpToolSupport.invoke(
            context,
            () -> {
              executed.set(true);
              return CallToolResult.builder().build();
            });

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();

    assertThat(text)
        .isEqualTo("ERROR AUTH-1001 (kailash.auth.unauthenticated): kailash.auth.unauthenticated");
    assertThat(executed).isFalse();
  }

  @Test
  void ok_serializerFailure_throwsInternalError() {
    tools.jackson.databind.ObjectMapper failing = mock(tools.jackson.databind.ObjectMapper.class);
    when(failing.writeValueAsString(any()))
        .thenThrow(new IllegalStateException("serializer broken"));
    assertThatThrownBy(() -> McpToolSupport.ok(failing, new Object()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage("[kailash-mcp] serialize tool result failed");
  }
}
