
package com.tomato.security;

import org.springframework.context.annotation.Bean;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        http
            .csrf(csrf -> csrf.disable())

            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )

            .authorizeHttpRequests(auth -> auth

                // Public endpoints
                .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                .requestMatchers(HttpMethod.POST, "/api/eval/actors").permitAll()
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/payments/webhook")
                    .permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers(
                    "/docs/**",
                    "/swagger-ui/**",
                    "/v3/api-docs/**"
                ).permitAll()

                // Customer endpoints
                .requestMatchers(HttpMethod.POST, "/api/orders")
                    .hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/orders/*")
                    .hasAnyRole("CUSTOMER", "ADMIN")

                // Restaurant endpoints
                .requestMatchers("/api/restaurants/**")
                    .hasAnyRole("RESTAURANT", "ADMIN")

                // Rider endpoints
                .requestMatchers("/api/riders/**")
                    .hasAnyRole("RIDER", "ADMIN")

                // Admin endpoints
                .requestMatchers("/api/admin/**")
                    .hasRole("ADMIN")

                // All other endpoints require authentication
                .anyRequest().authenticated()
            )

            .addFilterBefore(
                jwtAuthenticationFilter,
                UsernamePasswordAuthenticationFilter.class
            );

        return http.build();
    }
}
