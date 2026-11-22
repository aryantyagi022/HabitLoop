package com.habitloop.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.HabitLoopProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.util.ArrayList;
import java.util.List;

/**
 * Stateless security: no sessions, no cookies (so CSRF protection is not needed), every
 * non-public endpoint requires a valid JWT. Same-origin delivery via CloudFront means no CORS.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                                   HabitLoopProperties props,
                                                   AuthenticationEntryPoint entryPoint) throws Exception {
        List<String> open = new ArrayList<>(List.of(
                "/actuator/health/**", "/actuator/info", "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"));
        open.addAll(props.getSecurity().getPublicPaths());

        http.csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(open.toArray(String[]::new)).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** Returns RFC 7807 JSON, logs a greppable AUTH_FAILURE line (CloudWatch metric filter) and counts it. */
    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint(ObjectMapper mapper, MeterRegistry registry) {
        return (request, response, ex) -> {
            log.warn("AUTH_FAILURE method={} path={} reason={}", request.getMethod(), request.getRequestURI(), ex.getMessage());
            registry.counter("habitloop.auth.failures").increment();
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Missing or invalid token");
            pd.setTitle("Unauthorized");
            response.setStatus(401);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), pd);
        };
    }
}
