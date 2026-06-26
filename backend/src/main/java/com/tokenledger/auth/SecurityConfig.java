package com.tokenledger.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Spring Security 설정.
 * - 무상태(JWT) 세션
 * - permitAll: POST /auth/login, /actuator/health, /swagger-ui/**, /v3/api-docs/**, /api-docs/**
 * - POST /usage-events: ROLE_SERVICE (API 키 인증)
 * - ADMIN 쓰기: POST/PATCH/DELETE /budgets, POST /model-prices, POST /model-prices/sync,
 *   POST /usage/rollup/recompute, POST /usage/anomalies/detect
 * - 나머지 인증 필요: ROLE_VIEWER 또는 ROLE_ADMIN
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    private final ApiKeyAuthenticationFilter apiKeyFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtFilter,
                          ApiKeyAuthenticationFilter apiKeyFilter) {
        this.jwtFilter = jwtFilter;
        this.apiKeyFilter = apiKeyFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * JWT 필터가 Spring Boot의 서블릿 필터 체인에 자동 등록되지 않도록 비활성화.
     * Security 필터 체인 내에서만 동작해야 한다.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setEnabled(false);
        return bean;
    }

    /**
     * API 키 필터가 Spring Boot의 서블릿 필터 체인에 자동 등록되지 않도록 비활성화.
     * Security 필터 체인 내에서만 동작해야 한다.
     */
    @Bean
    public FilterRegistrationBean<ApiKeyAuthenticationFilter> apiKeyFilterRegistration(
            ApiKeyAuthenticationFilter filter) {
        FilterRegistrationBean<ApiKeyAuthenticationFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setEnabled(false);
        return bean;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // CSRF 비활성화 (무상태 REST API)
            .csrf(csrf -> csrf.disable())
            // 무상태 세션
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // 인증 실패 시 401 JSON 응답
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, e) -> {
                    res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    ObjectMapper mapper = new ObjectMapper();
                    mapper.findAndRegisterModules();
                    res.getWriter().write(mapper.writeValueAsString(Map.of(
                            "timestamp", OffsetDateTime.now().toString(),
                            "status", 401,
                            "error", "Unauthorized",
                            "message", e.getMessage()
                    )));
                })
                .accessDeniedHandler((req, res, e) -> {
                    res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    ObjectMapper mapper = new ObjectMapper();
                    mapper.findAndRegisterModules();
                    res.getWriter().write(mapper.writeValueAsString(Map.of(
                            "timestamp", OffsetDateTime.now().toString(),
                            "status", 403,
                            "error", "Forbidden",
                            "message", e.getMessage()
                    )));
                })
            )
            .authorizeHttpRequests(auth -> auth
                // 공개 엔드포인트
                .requestMatchers("/auth/login").permitAll()
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers("/v3/api-docs/**", "/api-docs/**").permitAll()

                // 수집 엔드포인트: API 키 인증 (ROLE_SERVICE)
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/usage-events")
                    .hasRole("SERVICE")

                // ADMIN 전용 쓰기 작업
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/budgets")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.PATCH, "/budgets/**")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/budgets/**")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/model-prices")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/model-prices/sync")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.PUT, "/model-prices/**")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/usage/rollup/recompute")
                    .hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/usage/anomalies/detect")
                    .hasRole("ADMIN")

                // 조회: VIEWER 또는 ADMIN
                .anyRequest().authenticated()
            )
            // API 키 필터를 JWT 필터보다 먼저 실행
            .addFilterBefore(apiKeyFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
