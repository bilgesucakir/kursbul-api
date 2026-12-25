package com.kursbul.api.config;

import com.kursbul.api.exception.ApiError;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI description of the API. Only exists when {@code springdoc.api-docs.enabled=true}, which only the
 * {@code local} profile sets. Prod never exposes it (docs/13-auth.md, "API docs (Swagger)").
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";
    private static final String ERROR_REF = "#/components/schemas/ApiError";

    @Bean
    OpenAPI kursbulOpenApi(ObjectProvider<BuildProperties> build) {
        BuildProperties props = build.getIfAvailable();
        String version = props != null ? props.getVersion() : "dev";
        Components components = new Components()
                .addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                        .description("Access token from POST /api/v1/auth/login (or a social sign-in)."));
        return new OpenAPI()
                .info(new Info().title("Kursbul API").version(version)
                        .description("Backend API for the iOS, Android and web apps. Auth and accounts: docs/13-auth.md. "
                                + "Reference data: docs/14-api-reference-data.md. Every error has the body {code, message}."))
                .servers(List.of(new Server().url("/")))
                .components(components)
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    /** Public auth endpoints get an empty security requirement; every operation gets the shared error responses. */
    @Bean
    OpenApiCustomizer commonResponsesCustomizer() {
        return openApi -> {
            ModelConverters.getInstance().readAll(ApiError.class).forEach(openApi.getComponents()::addSchemas);
            openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(op -> {
                boolean isPublic = isPublic(path);
                if (isPublic) {
                    op.setSecurity(List.of());
                } else {
                    addIfMissing(op, "401", "Missing, invalid or expired access token (UNAUTHENTICATED).");
                    addIfMissing(op, "403", "Not allowed: FORBIDDEN, EMAIL_NOT_VERIFIED or ACCOUNT_DISABLED.");
                }
                addIfMissing(op, "429", "Too many requests (TOO_MANY_REQUESTS or CODE_COOLDOWN). See the Retry-After header.");
            }));
        };
    }

    /** Same list as the public endpoints in SecurityConfig: /auth except logout, reference data, legal versions, public search and pages, beacons. */
    private static boolean isPublic(String path) {
        if (path.startsWith("/api/v1/auth/")) {
            return !path.equals("/api/v1/auth/logout");
        }
        if (path.equals("/api/v1/store/apple/notifications") || path.equals("/api/v1/store/google/notifications")) {
            return true;
        }
        return path.startsWith("/api/v1/reference/") || path.equals("/api/v1/legal/versions")
                || path.equals("/api/v1/courses/search") || path.equals("/api/v1/courses/map") || path.equals("/api/v1/courses/map/clusters") || path.equals("/api/v1/providers/search")
                || path.matches("/api/v1/(courses|providers)/\\{[^/]+}/public")
                || path.matches("/api/v1/courses/\\{[^/]+}/events/(contact-tap|apply-start)");
    }

    private static void addIfMissing(Operation op, String status, String description) {
        if (op.getResponses() != null && op.getResponses().containsKey(status)) {
            return;
        }
        Schema<?> ref = new Schema<>().$ref(ERROR_REF);
        op.getResponses().addApiResponse(status, new ApiResponse().description(description)
                .content(new Content().addMediaType("application/json", new MediaType().schema(ref))));
    }
}
