package com.kursbul.api.config;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.LocalImageStorage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the local image folder under {@code /local-images/**} so a developer sees the pictures without R2. Exists on the
 * profile {@code local} only (never prod, never test), reads GET only and needs no login, like the public R2 address.
 */
@Configuration
@Profile("local")
public class LocalImagesWebConfig implements WebMvcConfigurer {

    private final ImageStorage storage;

    public LocalImagesWebConfig(ImageStorage storage) {
        this.storage = storage;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (storage instanceof LocalImageStorage local) {
            registry.addResourceHandler("/local-images/**").addResourceLocations(local.root().toUri().toString());
        }
    }

    @Bean
    @Order(1)
    SecurityFilterChain localImagesFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/local-images/**"))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .requestCache(rc -> rc.disable())
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }
}
