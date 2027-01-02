/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  private static final String ERROR_PATH = "/error";

  private static final String ERROR_RESPONSE_SCHEMA = "ErrorResponse";

  public static final String EXT_SDK_INTERFACE = "x-kailash-sdk-interface";

  public static final String EXT_HTTP_VERB = "x-kailash-http-verb";

  public static final String EXT_BODY_ALLOWED = "x-kailash-body-allowed";

  public static final String EXT_STREAM_RESPONSE = "x-kailash-stream-response";

  private static final Map<String, String> PATH_TO_SDK_INTERFACE =
      Map.ofEntries(
          Map.entry("/api/slots", "com.wxcount.kailash.sdk.api.SlotApi"),
          Map.entry("/api/slots/{slotId}", "com.wxcount.kailash.sdk.api.SlotApi"),
          Map.entry("/api/slots/{slotId}/provision", "com.wxcount.kailash.sdk.api.SlotApi"),
          Map.entry("/api/slots/{slotId}/snapshot", "com.wxcount.kailash.sdk.api.SlotApi"),
          Map.entry("/api/slots/{slotId}/health", "com.wxcount.kailash.sdk.api.ProbeApi"),
          Map.entry("/api/slots/{slotId}/logs", "com.wxcount.kailash.sdk.api.ProbeApi"),
          Map.entry("/api/slots/{slotId}/stats", "com.wxcount.kailash.sdk.api.ProbeApi"),
          Map.entry(
              "/api/snapshots/{snapshotId}/restore", "com.wxcount.kailash.sdk.api.SnapshotApi"),
          Map.entry("/api/snapshots/{snapshotId}", "com.wxcount.kailash.sdk.api.SnapshotApi"),
          Map.entry("/api/snapshots", "com.wxcount.kailash.sdk.api.SnapshotApi"),
          Map.entry("/api/categories", "com.wxcount.kailash.sdk.api.CategoriesApi"),
          Map.entry("/api/categories/{category}", "com.wxcount.kailash.sdk.api.CategoriesApi"),
          Map.entry(
              "/api/categories/{category}/enable", "com.wxcount.kailash.sdk.api.CategoriesApi"),
          Map.entry(
              "/api/categories/{category}/disable", "com.wxcount.kailash.sdk.api.CategoriesApi"),
          Map.entry(
              "/api/categories/{category}/instances", "com.wxcount.kailash.sdk.api.InstancesApi"),
          Map.entry(
              "/api/categories/{category}/instances/{name}",
              "com.wxcount.kailash.sdk.api.InstancesApi"),

          Map.entry("/api/audit/events", "com.wxcount.kailash.sdk.api.AuditApi"),
          Map.entry("/api/audit/events/export", "com.wxcount.kailash.sdk.api.AuditApi"),
          Map.entry("/api/audit/stats", "com.wxcount.kailash.sdk.api.AuditApi"),
          Map.entry("/api/slots/{slotId}/history", "com.wxcount.kailash.sdk.api.AuditApi"),

          Map.entry("/api/slot-stats/samples", "com.wxcount.kailash.sdk.api.SlotStatsApi"),
          Map.entry("/api/slot-stats/hourly", "com.wxcount.kailash.sdk.api.SlotStatsApi"),
          Map.entry("/api/usage/summary", "com.wxcount.kailash.sdk.api.UsageApi"),

          Map.entry("/api/agent-metrics/refresh", "com.wxcount.kailash.sdk.api.AgentMetricsApi"),
          Map.entry("/api/admin/pg-pool/resources", "com.wxcount.kailash.sdk.api.PoolAdminApi"),
          Map.entry(
              "/api/admin/pg-pool/resources/{id}/discard",
              "com.wxcount.kailash.sdk.api.PoolAdminApi"));

  private static final Set<String> UNTAGGED_OPERATIONS =
      Set.of("GET /api/slots", "GET /api/snapshots");

  @Bean
  public OpenApiCustomizer kailashApiInfoCustomizer(BuildProperties buildProperties) {
    return (OpenAPI openApi) ->
        openApi.info(
            new Info()
                .title("Kailash API")
                .version(buildProperties.getVersion())
                .description(
                    "Kailash is an ephemeral test-resource control plane: acquire and release"
                        + " short-lived, isolated slots (PostgreSQL schemas, Elasticsearch indices,"
                        + " Redis databases, Hatchet tenants, MinIO buckets, MySQL databases,"
                        + " RabbitMQ vhosts, headless Chrome browsers, in-memory demo resources)"
                        + " through a REST API"
                        + " and serve them to parallel test runs. Every /api/* endpoint requires"
                        + " authentication. Two authentication modes exist (server-side"
                        + " kailash.auth.mode): local (default) manages accounts itself —"
                        + " authenticate with a Bearer token obtained via POST /api/auth/login;"
                        + " external delegates authentication to wxcount-iam — every request must"
                        + " carry a Bearer JWT issued by wxcount-iam (verified against the configured"
                        + " JWKS endpoint), the login endpoint is unavailable, and the local"
                        + " user-management write endpoints (POST /api/users, DELETE"
                        + " /api/users/{id}, PATCH /api/users/{id}/password, PATCH /api/users/me, PATCH"
                        + " /api/users/me/password) respond 501 AUTH-1011 because user"
                        + " management belongs to wxcount-iam; GET /api/users and GET /api/users/me"
                        + " still work and read the wxcount-iam user directory, including the role"
                        + " calculated by the server. Interactive documentation"
                        + " lives in the bundled management UI at the server root.")
                .contact(
                    new Contact()
                        .name("Kailash maintainers")
                        .email("suntoech@163.com")
                        .url("https://github.com/billgone/kailash"))
                .license(
                    new License()
                        .name("Business Source License 1.1")
                        .url("https://spdx.org/licenses/BUSL-1.1.html")));
  }

  @Bean
  public OpenApiCustomizer kailashHideErrorPathCustomizer() {
    return (OpenAPI openApi) -> {
      if (openApi.getPaths() != null) {
        openApi.getPaths().remove(ERROR_PATH);
      }
      if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
        openApi.getComponents().getSchemas().remove(ERROR_RESPONSE_SCHEMA);
      }
    };
  }

  @Bean
  public OpenApiCustomizer kailashSdkInterfaceTagger() {
    return (OpenAPI openApi) -> {
      if (openApi.getPaths() == null) {
        return;
      }
      openApi
          .getPaths()
          .forEach(
              (String path, PathItem item) -> {
                String sdkInterface = PATH_TO_SDK_INTERFACE.get(path);

                tagHttpVerb(item.getGet(), "get", false);
                tagHttpVerb(item.getPost(), "post", true);
                tagHttpVerb(item.getDelete(), "delete", false);
                tagHttpVerb(item.getPut(), "put", true);
                tagHttpVerb(item.getPatch(), "patch", true);

                if (sdkInterface != null) {
                  if (!UNTAGGED_OPERATIONS.contains("GET " + path)) {
                    tagSdkInterface(item.getGet(), sdkInterface);
                  }
                  tagSdkInterface(item.getPost(), sdkInterface);
                  tagSdkInterface(item.getDelete(), sdkInterface);
                  tagSdkInterface(item.getPut(), sdkInterface);
                  tagSdkInterface(item.getPatch(), sdkInterface);
                }
              });
    };
  }

  @Bean
  public OpenApiCustomizer kailashStreamResponseTagger() {
    return (OpenAPI openApi) -> {
      if (openApi.getPaths() == null) {
        return;
      }
      openApi
          .getPaths()
          .values()
          .forEach(
              (PathItem item) -> {
                Stream.of(
                        item.getGet(),
                        item.getPost(),
                        item.getPut(),
                        item.getPatch(),
                        item.getDelete())
                    .forEach(OpenApiConfig::tagStreamResponse);
              });
    };
  }

  private static void tagStreamResponse(Operation op) {
    if (op == null || op.getResponses() == null) {
      return;
    }
    op.getResponses()
        .forEach(
            (String code, ApiResponse response) -> {
              if (code == null
                  || code.length() != 3
                  || code.charAt(0) != '2'
                  || response.getContent() == null) {
                return;
              }
              boolean isStream =
                  response.getContent().values().stream()
                      .map(MediaType::getSchema)
                      .filter(Objects::nonNull)
                      .anyMatch(schema -> "byte".equals(schema.getFormat()));
              if (isStream) {
                op.addExtension(EXT_STREAM_RESPONSE, true);
              }
            });
  }

  private static void tagHttpVerb(Operation op, String httpVerb, boolean bodyAllowed) {
    if (op == null) {
      return;
    }
    op.addExtension(EXT_HTTP_VERB, httpVerb);
    op.addExtension(EXT_BODY_ALLOWED, bodyAllowed);
  }

  private static void tagSdkInterface(Operation op, String sdkInterface) {
    if (op == null) {
      return;
    }
    op.addExtension(EXT_SDK_INTERFACE, sdkInterface);
  }

  private static final String SLOT_SPEC_SCHEMA = SlotSpec.class.getSimpleName();

  private static final String SEED_SPEC_SCHEMA = SeedSpec.class.getSimpleName();

  private static final String CONNECTION_SCHEMA = ResourceConnection.class.getSimpleName();

  private static final String SCHEMA_REF_PREFIX = "#/components/schemas/";

  @Bean
  public OpenApiCustomizer kailashSpecSubtypeSchemaCustomizer(SpecModuleRegistry specs) {
    return (OpenAPI openApi) -> {
      Components components = openApi.getComponents();
      if (components == null) {
        return;
      }
      Map<String, Schema> schemas = components.getSchemas();
      if (schemas == null) {
        schemas = new LinkedHashMap<>();
        components.setSchemas(schemas);
      }

      List<SpecModule> modules =
          specs.data().stream()
              .sorted(
                  java.util.Comparator.comparing(
                      m -> SpecModuleRegistry.typeName(m.slotSpecType())))
              .toList();

      @SuppressWarnings("PMD.UseConcurrentHashMap")
      Map<String, String> slotMapping = new LinkedHashMap<>();
      List<Schema> slotOneOf = new java.util.ArrayList<>();
      for (SpecModule module : modules) {
        String category = SpecModuleRegistry.typeName(module.slotSpecType());
        String ref = addSubtypeSchema(schemas, module.slotSpecType(), category);
        slotOneOf.add(refSchema(ref));
        slotMapping.put(category, ref);
      }
      applyPolymorphism(schemas.get(SLOT_SPEC_SCHEMA), slotOneOf, slotMapping);

      @SuppressWarnings("PMD.UseConcurrentHashMap")
      Map<String, String> seedMapping = new LinkedHashMap<>();
      List<Schema> seedOneOf = new java.util.ArrayList<>();
      for (SpecModule module : modules) {
        if (module.seedSpecType() == null) {
          continue;
        }
        String category = SpecModuleRegistry.typeName(module.slotSpecType());
        String ref = addSubtypeSchema(schemas, module.seedSpecType(), category);
        seedOneOf.add(refSchema(ref));
        seedMapping.put(category, ref);
      }
      if (!seedOneOf.isEmpty()) {
        applyPolymorphism(schemas.get(SEED_SPEC_SCHEMA), seedOneOf, seedMapping);
      }

      List<SpecModule> connectionModules =
          modules.stream()
              .sorted(java.util.Comparator.comparing(m -> connectionTypeName(m.connectionType())))
              .toList();

      @SuppressWarnings("PMD.UseConcurrentHashMap")
      Map<String, String> connectionMapping = new LinkedHashMap<>();
      List<Schema> connectionOneOf = new java.util.ArrayList<>();
      for (SpecModule module : connectionModules) {
        String category = connectionTypeName(module.connectionType());
        String ref = addSubtypeSchema(schemas, module.connectionType(), category);
        connectionOneOf.add(refSchema(ref));
        connectionMapping.put(category, ref);
      }
      applyPolymorphism(schemas.get(CONNECTION_SCHEMA), connectionOneOf, connectionMapping);
    };
  }

  private static String connectionTypeName(Class<? extends ResourceConnection> connectionType) {
    JsonTypeName anno = connectionType.getAnnotation(JsonTypeName.class);
    if (anno == null || anno.value().isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "SpecModule connection class is missing @JsonTypeName: " + connectionType.getName());
    }
    return anno.value();
  }

  private static String addSubtypeSchema(
      Map<String, Schema> schemas, Class<?> subtype, String category) {
    Map<String, Schema> resolved = ModelConverters.getInstance().readAll(subtype);
    for (Map.Entry<String, Schema> entry : resolved.entrySet()) {
      Schema<?> schema = entry.getValue();
      if (entry.getKey().equals(subtype.getSimpleName())) {
        Map<String, Schema> props = schema.getProperties();
        if (props == null) {
          props = new LinkedHashMap<>();
          schema.setProperties(props);
        }
        Schema<String> categoryProp = new Schema<>();

        categoryProp.addType("string");
        categoryProp.setDefault(category);
        props.put("category", categoryProp);

        schemas.put(entry.getKey(), schema);
      } else {
        schemas.putIfAbsent(entry.getKey(), schema);
      }
    }
    return SCHEMA_REF_PREFIX + subtype.getSimpleName();
  }

  private static Schema refSchema(String ref) {
    Schema schema = new Schema<>();
    schema.set$ref(ref);
    return schema;
  }

  private static void applyPolymorphism(
      Schema base, List<Schema> oneOf, Map<String, String> mapping) {
    if (base == null) {
      return;
    }

    base.setType(null);
    base.setTypes(null);
    base.setProperties(null);

    base.setRequired(null);
    base.setOneOf(oneOf);
    Discriminator discriminator =
        base.getDiscriminator() != null ? base.getDiscriminator() : new Discriminator();
    discriminator.setPropertyName("category");
    discriminator.setMapping(mapping);
    base.setDiscriminator(discriminator);
  }
}
