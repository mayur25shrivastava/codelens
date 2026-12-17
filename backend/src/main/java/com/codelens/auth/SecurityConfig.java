package com.codelens.auth;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ErrorResponse;
import com.codelens.common.web.RequestIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Two filter chains. /actuator/** (health public, Prometheus metrics behind HTTP basic) and everything else, which in
 * jwt mode needs a valid bearer access token except the few public routes, and in dev mode needs nothing.
 * No sessions and no CSRF tokens: requests carry a bearer token, never an ambient credential. The one cookie
 * (refresh token) is SameSite=Strict, HttpOnly, and only sent to /api/auth.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final Set<String> PUBLIC_PATHS = Set.of("/api/health", "/api/auth/register", "/api/auth/login",
            "/api/auth/refresh", "/api/auth/logout");

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @Order(1)
    SecurityFilterChain actuatorChain(HttpSecurity http, PasswordEncoder encoder, CodeLensProperties props) throws Exception {
        String password = props.auth().metricsPassword();
        InMemoryUserDetailsManager metricsUser = password == null || password.isBlank()
                ? new InMemoryUserDetailsManager() // nobody can log in, so /actuator/prometheus stays closed
                : new InMemoryUserDetailsManager(User.withUsername("prometheus").password(encoder.encode(password))
                        .roles("METRICS").build());
        http.securityMatcher("/actuator/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .userDetailsService(metricsUser)
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/prometheus").hasRole("METRICS")
                        .anyRequest().denyAll());
        return http.build();
    }

    @Configuration
    @ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "jwt", matchIfMissing = true)
    static class JwtSecurity {

        @Bean
        @Order(2)
        SecurityFilterChain apiChain(HttpSecurity http, JwtService jwt, ObjectMapper json) throws Exception {
            DefaultBearerTokenResolver defaultResolver = new DefaultBearerTokenResolver();
            // Public routes ignore an Authorization header, so a stale token cannot break login or the health badge.
            BearerTokenResolver resolver = (HttpServletRequest req) ->
                    PUBLIC_PATHS.contains(req.getRequestURI()) ? null : defaultResolver.resolve(req);

            JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
            authorities.setAuthoritiesClaimName("role");
            authorities.setAuthorityPrefix("ROLE_");
            JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
            converter.setJwtGrantedAuthoritiesConverter(authorities);

            http.csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(a -> a
                            // Internal container re-dispatches (finishing an SSE stream, error pages) carry no token.
                            .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                            .requestMatchers(PUBLIC_PATHS.toArray(String[]::new)).permitAll()
                            .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                            .anyRequest().authenticated())
                    .oauth2ResourceServer(o -> o
                            .bearerTokenResolver(resolver)
                            .jwt(j -> j.decoder(jwt.decoder()).jwtAuthenticationConverter(converter))
                            .authenticationEntryPoint((req, res, ex) -> write(json, res, 401, "UNAUTHENTICATED", "Sign in to continue."))
                            .accessDeniedHandler((req, res, ex) -> write(json, res, 403, "FORBIDDEN", "You are not allowed to do that.")))
                    .exceptionHandling(e -> e
                            .authenticationEntryPoint((req, res, ex) -> write(json, res, 401, "UNAUTHENTICATED", "Sign in to continue."))
                            .accessDeniedHandler((req, res, ex) -> write(json, res, 403, "FORBIDDEN", "You are not allowed to do that.")));
            return http.build();
        }
    }

    @Configuration
    @ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "dev")
    static class DevSecurity {

        @Bean
        @Order(2)
        SecurityFilterChain devChain(HttpSecurity http) throws Exception {
            http.csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll());
            return http.build();
        }
    }

    private static void write(ObjectMapper json, HttpServletResponse res, int status, String code, String message)
            throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        if (status == 401) {
            res.setHeader("WWW-Authenticate", "Bearer");
        }
        json.writeValue(res.getOutputStream(), new ErrorResponse(Instant.now(), status, code, message,
                MDC.get(RequestIdFilter.MDC_KEY), List.of()));
    }
}
