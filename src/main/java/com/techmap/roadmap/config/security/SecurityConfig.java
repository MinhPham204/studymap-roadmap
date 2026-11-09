package com.techmap.roadmap.config.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

@Configuration
@RequiredArgsConstructor
@EnableWebSecurity
@EnableMethodSecurity
@Slf4j
public class SecurityConfig {
    private final String[] PUBLIC_ENDPOINTS = {
            "/api-docs",
            "/api-docs/**",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/swagger-ui/index.html",
            "/actuator/**",
            "/api/roadmap/public",
            "/api/roadmap/public/**"
    };
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;

    @Bean
    @Order(1)
    public SecurityFilterChain embeddingSourceSecurity(HttpSecurity http,
            @Value("${app.embedding-source.issuer:}") String issuer,
            @Value("${app.embedding-source.jwk-set-uri:}") String jwkSetUri,
            @Value("${app.embedding-source.client-id:}") String clientId,
            @Value("${app.embedding-source.service-subject:}") String serviceSubject) throws Exception {
        // Missing configuration fails closed and does not break unrelated endpoints.
        JwtDecoder decoder = issuer.isBlank() || jwkSetUri.isBlank() || clientId.isBlank() || serviceSubject.isBlank()
                ? token -> { throw new BadJwtException("Embedding service identity is not configured"); }
                : EmbeddingServiceIdentity.decoder(jwkSetUri, issuer, clientId, serviceSubject);
        return http.securityMatcher("/internal/embedding-sources/**")
                .authorizeHttpRequests(request -> request.anyRequest().hasAuthority("SCOPE_embedding-source:read"))
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(decoder)))
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain filterChain(HttpSecurity httpSecurity) throws Exception {
        httpSecurity
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(request -> request
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        // Public Published reads still pass through CheckRoadmapAccess,
                        // which rejects anonymous access to non-public roadmaps.
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/api/roadmap/*/published").permitAll()
                        // Community is readable by guests; only GET is allowed, writes still need a token.
                        .requestMatchers(HttpMethod.GET, "/learning/api/v1/community/**", "/api/v1/community/**").permitAll()
                        .anyRequest().authenticated());

        // Config oauth2 — gateway relays Authorization header, no cookie resolver
        // needed
        httpSecurity.oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwtConfigurer -> {
                    jwtConfigurer.jwtAuthenticationConverter(jwtAuthenticationConverter());
                }).authenticationEntryPoint(jwtAuthenticationEntryPoint));

        // Disable csrf
        httpSecurity.csrf(AbstractHttpConfigurer::disable);
        return httpSecurity.build();
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new CustomAuthoritiesConverter());
        return converter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        org.springframework.web.cors.CorsConfiguration configuration = new org.springframework.web.cors.CorsConfiguration();
        // Allow all origins — CORS is enforced at the API Gateway level
        configuration.setAllowedOriginPatterns(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("*"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        log.info("🌐 CORS allowed origin patterns: {}", configuration.getAllowedOriginPatterns());
        log.info("🌐 CORS allowed methods: {}", configuration.getAllowedMethods());
        return source;
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        return new TrustedGatewayJwtDecoder();
    }
}
