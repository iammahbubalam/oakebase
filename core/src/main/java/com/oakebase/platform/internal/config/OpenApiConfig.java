package com.oakebase.platform.internal.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publishes the OpenAPI spec springdoc generates from the existing controllers and DTO records —
 * browsable at {@code /swagger-ui.html}, raw at {@code /v3/api-docs}. Registers the bearer scheme
 * so "Authorize" in the UI attaches a real access token to every "try it out" call; it does not
 * grant one — sign in through {@code /api/v1/auth/login} first, same as any other client.
 */
@Configuration
class OpenApiConfig {

    private static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    OpenAPI oakebaseOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Oakebase API")
                        .version("v1")
                        .description("Single-tenant, multi-branch ERP. Every state-changing "
                                + "endpoint accepts an Idempotency-Key header; see each "
                                + "operation for its exact error codes."))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
