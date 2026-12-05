package com.kursbul.api.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

/**
 * Lets the OpenAPI document and Swagger UI be read without a login, only when {@code springdoc.api-docs.enabled=true}
 * (profile "local"). A separate chain: no bearer filter and no email-verified filter apply to these GET paths, and the
 * Content-Security-Policy is relaxed just for the UI. When the property is off this bean does not exist, so the main
 * chain's default deny covers these paths.
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class ApiDocsSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain apiDocsFilterChain(HttpSecurity http) throws Exception {
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        http
                .securityMatcher(new OrRequestMatcher(
                        paths.matcher(HttpMethod.GET, "/v3/api-docs/**"),
                        paths.matcher(HttpMethod.GET, "/v3/api-docs"),
                        paths.matcher(HttpMethod.GET, "/v3/api-docs.yaml"),
                        paths.matcher(HttpMethod.GET, "/swagger-ui/**"),
                        paths.matcher(HttpMethod.GET, "/swagger-ui.html")))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .requestCache(rc -> rc.disable())
                .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'")))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }
}
