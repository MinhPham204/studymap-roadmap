package com.techmap.roadmap.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

        @Bean
        public OpenAPI openAPI(@Value("${open.api.title}") String title,
                        @Value("${open.api.version}") String version,
                        @Value("${open.api.description}") String description,
                        @Value("${open.api.serverUrl}") String serverUrl,
                        @Value("${open.api.serverName}") String serverName) {
                return new OpenAPI().info(new Info().title(title)
                                .version(version)
                                .description(description))
                                .servers(List.of(new Server().url(serverUrl).description(serverName)))
                                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                                .components(new Components().addSecuritySchemes("bearerAuth",
                                                new SecurityScheme()
                                                                .type(SecurityScheme.Type.HTTP)
                                                                .scheme("bearer")
                                                                .bearerFormat("JWT")));
        }

        @Bean
        public GroupedOpenApi groupedOpenApi() {
                return GroupedOpenApi.builder()
                                .group("roadmap-service-docs")
                                .packagesToScan("com.techmap.roadmap.controller", "com.techmap.learning.controller")
                                .build();
        }
}
