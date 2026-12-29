package com.prdmanage.config;

import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.RequestIds;
import com.prdmanage.module.auth.AuthService;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ApiErrors errors,
                                            UrlBasedCorsConfigurationSource cors, AuthService auth) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(customizer -> customizer.configurationSource(cors))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(handler -> handler
                        .authenticationEntryPoint((request, response, failure) -> errors.write(
                                request, response, new ApiException(
                                        HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录")))
                        .accessDeniedHandler((request, response, failure) -> errors.write(
                                request, response, new ApiException(
                                        HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限"))))
                .addFilterBefore(auth.filter(errors), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/users/options", "/api/users/*/profile",
                                "/api/dictionaries/options")
                                .authenticated()
                        .requestMatchers("/api/rd-projects/imports", "/api/rd-projects/imports/**")
                                .hasRole("SYSTEM_ADMIN")
                        .requestMatchers("/api/issues/historical-status", "/api/issues/historical-status/**",
                                "/api/presales-supports/historical-status",
                                "/api/presales-supports/historical-status/**").hasRole("SYSTEM_ADMIN")
                        .requestMatchers("/api/departments", "/api/departments/**", "/api/users", "/api/users/**",
                                "/api/dictionaries", "/api/dictionaries/**", "/api/oa-sync/**",
                                "/api/system/database", "/api/system/database/**", "/api/system/security-audit",
                                "/api/roles", "/api/roles/**", "/api/permissions", "/api/permissions/**").hasRole("SYSTEM_ADMIN")
                        .anyRequest().authenticated())
                .build();
    }

    @Bean
    UrlBasedCorsConfigurationSource corsConfigurationSource(@Value("${PRD_CORS_ORIGINS:}") String origins) {
        var config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim)
                .filter(origin -> !origin.isEmpty() && !"*".equals(origin)).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", RequestIds.HEADER));
        config.setExposedHeaders(List.of(RequestIds.HEADER, "Content-Disposition", "Retry-After"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
