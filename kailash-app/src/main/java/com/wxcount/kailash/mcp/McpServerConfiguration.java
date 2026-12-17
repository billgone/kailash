/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpServerConfiguration {

  private static final String MCP_ENDPOINT = "/api/mcp";

  @Bean
  HttpServletStatelessServerTransport mcpTransport() {
    return HttpServletStatelessServerTransport.builder()
        .messageEndpoint(MCP_ENDPOINT)
        .contextExtractor(
            request -> {

              CurrentUser user = AuthContext.get();
              return McpTransportContext.create(Map.of(McpToolSupport.CONTEXT_KEY, user));
            })
        .build();
  }

  @Bean
  McpStatelessSyncServer mcpStatelessServer(
      HttpServletStatelessServerTransport transport,
      List<McpToolProvider> providers,
      ObjectProvider<BuildProperties> buildProperties) {
    List<SyncToolSpecification> specs = new ArrayList<>();
    for (McpToolProvider provider : providers) {
      specs.addAll(provider.tools());
    }
    BuildProperties bp = buildProperties.getIfAvailable();
    return McpServer.sync(transport)
        .serverInfo("kailash", bp == null ? "dev" : bp.getVersion())
        .instructions(
            "MCP interface to the kailash test-resource manager: slot lifecycle + read-only queries + "
                + "category capability discovery. When unsure how to acquire a category, call "
                + "describe_category first for the field list and a copy-paste usage example.")
        .tools(specs)
        .build();
  }

  @Bean
  ServletRegistrationBean<HttpServletStatelessServerTransport> mcpServlet(
      HttpServletStatelessServerTransport transport, McpStatelessSyncServer mcpStatelessServer) {

    ServletRegistrationBean<HttpServletStatelessServerTransport> registration =
        new ServletRegistrationBean<>(transport, MCP_ENDPOINT);
    registration.setAsyncSupported(true);
    return registration;
  }
}
