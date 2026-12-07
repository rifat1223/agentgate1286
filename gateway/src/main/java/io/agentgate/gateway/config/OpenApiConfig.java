package io.agentgate.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

/** OpenAPI document for the API (C3). Swagger UI's Authorize button accepts Basic (people) or Bearer (agents). */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI agentGateOpenApi() {
        return new OpenAPI()
                .info(new Info().title("AgentGate API").version("1.0.0")
                        .description("Governance gateway for AI agents' tool calls. Agents use /oauth2/token and /mcp; "
                                + "people use the admin, approval and audit endpoints."))
                .components(new Components()
                        .addSecuritySchemes("basic", new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("basic"))
                        .addSecuritySchemes("bearer", new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("basic"))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
