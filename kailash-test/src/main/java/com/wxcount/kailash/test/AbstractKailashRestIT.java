/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.dto.CreateUserRequest;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(
    classes = KailashItApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@TestPropertySource(
    locations = "classpath:kailash-it-meta-db.properties",
    properties = {

      "wxcount.tenant.routing.enabled=false",
      "wxcount.event.broadcast.enabled=false",
      "wxcount.event.hub.enabled=false",

      "wxcount.i18n.additional-basenames=i18n/kailash-messages",

      "kailash.auth.root-password=it-root-pwd-012",

      "spring.ai.openai.base-url=http://localhost:4000",
      "spring.ai.openai.api-key=it-placeholder-key",

      "wxcount.framework.llm.enabled=false",

      "spring.autoconfigure.exclude="
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchRestClientAutoConfiguration,"
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchClientAutoConfiguration,"
          + "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration"
    })

@SuppressWarnings({"PMD.AbstractClassWithoutAbstractMethod", "PMD.CouplingBetweenObjects"})
public abstract class AbstractKailashRestIT {

  static {

    KailashItMetaDb.deleteDatabaseFiles();
  }

  @DynamicPropertySource
  static void externalMockUrls(DynamicPropertyRegistry registry) {
    registry.add("kailash.auth.external.jwks-url", ExternalAuthTestSupport::jwksUrl);
    registry.add("kailash.auth.external.iam-base-url", ExternalAuthTestSupport::directoryBaseUrl);
  }

  @LocalServerPort protected int port;

  @SuppressFBWarnings("URF_UNREAD_PUBLIC_OR_PROTECTED_FIELD")
  protected TestRestTemplate rest;

  private TestRestTemplate anonRest;

  protected static final String IT_ROOT_PASSWORD = "it-root-pwd-012";

  public static final String EXTERNAL_IT_PROFILE = "external-it";

  public static final String BASIC_AUTH_IT_PROFILE = "basic-auth-it";

  protected static final String IT_USER = "it-runner";

  protected static final String IT_USER_PASSWORD = IT_USER + "-pass123";

  private static final ObjectMapper ASSERT_JSON = new ObjectMapper();

  @Autowired
  void configureAuth(TestRestTemplate template, RestTemplateBuilder builder) {
    this.anonRest = template;
    this.restTemplateBuilder = builder;
  }

  protected TestRestTemplate anonRest() {
    return anonRest;
  }

  @SuppressFBWarnings("UWF_FIELD_NOT_INITIALIZED_IN_CONSTRUCTOR")
  private RestTemplateBuilder restTemplateBuilder;

  @Value("${kailash.auth.mode:local}")
  private String authMode;

  private boolean externalAuth() {
    return "external".equals(authMode);
  }

  protected TestRestTemplate bearerRest(String token) {
    ClientHttpRequestInterceptor bearer =
        (request, body, execution) -> {
          request.getHeaders().setBearerAuth(token);
          return execution.execute(request, body);
        };
    TestRestTemplate client = new TestRestTemplate(restTemplateBuilder.interceptors(bearer));
    client.setUriTemplateHandler(anonRest().getRestTemplate().getUriTemplateHandler());
    return client;
  }

  protected TestRestTemplate rootRest() {
    if (externalAuth()) {
      return bearerRest(ExternalAuthTestSupport.rootToken());
    }
    return localRootRest();
  }

  protected TestRestTemplate loginRest(String username, String password) {
    return bearerRest(loginToken(username, password));
  }

  protected TestRestTemplate userRest(String username) {
    if (externalAuth()) {
      return bearerRest(ExternalAuthTestSupport.signToken(username, username, List.of()));
    }
    ResponseEntity<String> resp =
        rootRest()
            .postForEntity(
                "/api/users",
                new CreateUserRequest(
                    username, username, username + "-pass123", "USER", null, null),
                String.class);
    HttpStatusCode status = resp.getStatusCode();
    if (!status.is2xxSuccessful() && status.value() != 409) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "[kailash-test] userRest failed to create user: username=" + username + " → " + status);
    }
    return loginRest(username, username + "-pass123");
  }

  @SuppressFBWarnings("UWF_FIELD_NOT_INITIALIZED_IN_CONSTRUCTOR")
  protected JdbcTemplate metaJdbc;

  @Autowired
  void configureMetaDb(DataSource metaDataSource) {
    this.metaJdbc = new JdbcTemplate(metaDataSource);
  }

  @Autowired private ApplicationContext applicationContext;

  @Autowired(required = false)
  void configureEmbeddedCatalog(
      org.springframework.beans.factory.ObjectProvider<DynamicAgentInstanceCatalog> provider) {
    this.embeddedCatalog = provider.getIfAvailable();
  }

  private DynamicAgentInstanceCatalog embeddedCatalog;

  @Autowired(required = false)
  void configureEmbeddedDrivers(
      org.springframework.beans.factory.ObjectProvider<
              com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry>
          provider) {
    this.embeddedDrivers = provider.getIfAvailable();
  }

  private com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry embeddedDrivers;

  protected EmbeddedRegistrar embeddedAgent() {
    if (embeddedCatalog == null || embeddedDrivers == null || metaJdbc == null) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "[kailash-test] embedded agent base not assembled in this context — the IT context must"
              + " boot KailashItApplication (EmbeddedAgentConfiguration on the com.wxcount scan"
              + " path)");
    }
    return new EmbeddedRegistrar(metaJdbc, embeddedCatalog, embeddedDrivers);
  }

  @BeforeEach
  protected void ensureItRunner() {
    if (externalAuth()) {
      this.rest = bearerRest(ExternalAuthTestSupport.userToken());
      return;
    }
    this.rest = userRest(IT_USER);
  }

  @BeforeEach
  protected void assertNoEmbeddedAgentRow() {
    Long embeddedRows =
        metaJdbc.queryForObject(
            "SELECT COUNT(*) FROM ka_agent WHERE agent_id = 'agent-embedded'", Long.class);
    assertEquals(
        0L,
        embeddedRows == null ? 0L : embeddedRows,
        "ka_agent 里残留 agent-embedded 行（pool=PROVIDER）——某个上游测试类调 registerEmbedded 后没清理："
            + "参照 DeregisterAcquireRaceIT.resetInstances / ChromeRelayLifecycleIT.deregisterInstance /"
            + " MysqlSlotLifecycleIT.deregisterInstances 的 teardown 补同款"
            + " DELETE FROM ka_agent WHERE agent_id = 'agent-embedded'");
  }

  private static final ParameterizedTypeReference<List<CategoryInfo>> CATEGORY_LIST_TYPE =
      new ParameterizedTypeReference<>() {};

  @BeforeEach
  protected void enableAllCategories() {
    TestRestTemplate admin = externalAuth() ? rootRest() : localRootRest();
    List<CategoryInfo> categories =
        admin
            .exchange("/api/categories", HttpMethod.GET, HttpEntity.EMPTY, CATEGORY_LIST_TYPE)
            .getBody();
    if (categories == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "[kailash-test] GET /api/categories returned a null body——engine not ready?");
    }
    for (CategoryInfo category : categories) {
      ResponseEntity<Void> resp =
          admin.postForEntity(
              "/api/categories/" + category.category() + "/enable", null, Void.class);
      if (!resp.getStatusCode().is2xxSuccessful()) {
        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "[kailash-test] failed to enable category: "
                + category.category()
                + " → "
                + resp.getStatusCode());
      }
    }
  }

  protected TestRestTemplate localRootRest() {
    return loginRest("root", IT_ROOT_PASSWORD);
  }

  protected String loginToken(String username, String password) {
    ResponseEntity<LoginResult> resp =
        anonRest()
            .postForEntity(
                "/api/auth/login", new LoginRequest(username, password), LoginResult.class);
    if (resp.getStatusCode() != HttpStatus.OK || resp.getBody() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "[kailash-test] login failed: username=" + username + ", status=" + resp.getStatusCode());
    }
    String token = resp.getBody().token();
    if (token == null || token.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "[kailash-test] login response missing token: username="
              + username
              + ", status="
              + resp.getStatusCode());
    }
    return token;
  }

  protected static void assertBearerRevoked(ResponseEntity<String> resp, String label) {
    assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode(), label + " 应 401");
    JsonNode body = ASSERT_JSON.readTree(resp.getBody());
    assertEquals(
        "kailash.auth.token_expired",
        body.get("messageKey").asText(),
        label + " 的 messageKey 应为 token_expired");
    assertEquals("AUTH-1003", body.get("code").asText(), label + " 的 code 应为 AUTH-1003");
  }

  @AfterEach
  protected void resetMetaDb() {
    metaJdbc.update("DELETE FROM ka_audit_event");
    metaJdbc.update("DELETE FROM ka_snapshot");
    metaJdbc.update("DELETE FROM ka_slot");
    metaJdbc.update("DELETE FROM ka_category_enablement");
    metaJdbc.update("DELETE FROM ka_credential_group");
    metaJdbc.update("DELETE FROM ka_token");

    metaJdbc.update("DELETE FROM ka_user WHERE username NOT IN ('root', 'it-runner')");

    for (TypedCache<?, ?> cache : applicationContext.getBeansOfType(TypedCache.class).values()) {
      cache.invalidateAll();
    }
  }
}
