package com.pdk.job.auth.config;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import com.pdk.job.auth.service.JwtTokens;
import com.pdk.job.auth.service.RefreshSessions;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.DelegatingFilterProxyRegistrationBean;
import org.springframework.dao.DataAccessException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class ApiSecurityConfig {
    @Bean
    DelegatingFilterProxyRegistrationBean apiSecurityFilterRegistration() {
        var registration = new DelegatingFilterProxyRegistrationBean("springSecurityFilterChain");
        registration.setOrder(-100);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
        return registration;
    }

    @Bean
    UrlBasedCorsConfigurationSource apiCors() {
        var source = new UrlBasedCorsConfigurationSource();
        var cors = new CorsConfiguration();
        // This milestone supports same-origin HTTPS only.
        cors.setAllowedOrigins(List.of());
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN", "Authorization"));
        cors.setAllowCredentials(false);
        source.registerCorsConfiguration("/**", cors);
        return source;
    }

    @Bean
    @Order(2)
    SecurityFilterChain endpointGate(HttpSecurity http, UrlBasedCorsConfigurationSource apiCors, Environment env) throws Exception {
        boolean development = env.acceptsProfiles(Profiles.of("development & !production"));
        common(http, apiCors);
        // This chain does not use cookie authentication. Registration is same-origin JSON with Strict cookies.
        http.csrf(AbstractHttpConfigurer::disable).authorizeHttpRequests(routes -> {
            routes.requestMatchers(HttpMethod.GET, "/health").permitAll();
            routes.requestMatchers(HttpMethod.HEAD, "/health").permitAll();
            if (development) {
                routes.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/resend-otp",
                        "/api/auth/verify-email").permitAll();
                routes.requestMatchers(HttpMethod.GET, "/api/job-posts", "/api/job-posts/{id}").permitAll();
                routes.requestMatchers(HttpMethod.HEAD, "/api/job-posts", "/api/job-posts/{id}").permitAll();
            }
            routes.anyRequest().denyAll();
        });
        return http.build();
    }

    @Configuration(proxyBeanMethods = false)
    @JwtEnabled
    static class TokenSecurity {
        @Bean
        CookieCsrfTokenRepository authCsrfCookies() {
            var repository = new CookieCsrfTokenRepository();
            repository.setCookieName("__Host-gjn-csrf");
            repository.setHeaderName("X-CSRF-TOKEN");
            repository.setCookieCustomizer(cookie -> cookie.path("/").secure(true).httpOnly(true).sameSite("Strict"));
            return repository;
        }

        @Bean
        @Order(1)
        SecurityFilterChain tokenEndpoints(HttpSecurity http, UrlBasedCorsConfigurationSource apiCors,
                CookieCsrfTokenRepository csrf, JwtTokens jwt, RefreshSessions sessions,
                @Value("${gjn.auth.google-sign-in-enabled:false}") boolean google) throws Exception {
            common(http, apiCors);
            var bearer = new DefaultBearerTokenResolver();
            var paths = PathPatternRequestMatcher.withDefaults();
            var createJob = paths.matcher(HttpMethod.POST, "/api/job-posts");
            var apply = paths.matcher(HttpMethod.POST, "/email/send");
            var adminJobs = paths.matcher("/api/admin/job-posts/**");
            http.securityMatcher(new org.springframework.security.web.util.matcher.OrRequestMatcher(
                            paths.matcher("/api/auth/forgot-password"), paths.matcher("/api/auth/resend-reset-otp"),
                            paths.matcher("/api/auth/verify-reset-otp"), paths.matcher("/api/auth/reset-password"),
                            paths.matcher("/api/auth/login"), paths.matcher("/api/auth/refresh"),
                            paths.matcher("/api/auth/logout"), paths.matcher("/api/auth/me"),
                            paths.matcher("/api/auth/csrf"), paths.matcher("/api/auth/google"),
                            paths.matcher("/api/auth/google/attempt"), paths.matcher("/api/auth/google/link"),
                            paths.matcher("/api/auth/google/link/attempt"), createJob, apply, adminJobs))
                    .csrf(config -> config.csrfTokenRepository(csrf)
                            .withObjectPostProcessor(new ObjectPostProcessor<CsrfFilter>() {
                                @Override
                                public <O extends CsrfFilter> O postProcess(O filter) {
                                    // Keep CSRF enabled on the Google link POSTs even with a bearer token.
                                    filter.setRequireCsrfProtectionMatcher(request ->
                                            CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)
                                            && !createJob.matches(request) && !apply.matches(request) && !adminJobs.matches(request));
                                    return filter;
                                }
                            }))
                    .authorizeHttpRequests(routes -> {
                        if (google) {
                            routes.requestMatchers(HttpMethod.POST, "/api/auth/google", "/api/auth/google/attempt").permitAll();
                            routes.requestMatchers(HttpMethod.POST, "/api/auth/google/link", "/api/auth/google/link/attempt")
                                    .authenticated();
                        }
                        routes.requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/refresh", "/api/auth/logout").permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/auth/forgot-password", "/api/auth/resend-reset-otp",
                                        "/api/auth/verify-reset-otp", "/api/auth/reset-password").permitAll()
                                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                                .requestMatchers(createJob).hasRole("ADMIN")
                                .requestMatchers(apply).hasRole("CANDIDATE")
                                .requestMatchers(HttpMethod.GET, "/api/admin/job-posts", "/api/admin/job-posts/{id}").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.HEAD, "/api/admin/job-posts", "/api/admin/job-posts/{id}").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/admin/job-posts/import",
                                        "/api/admin/job-posts/import/preview").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PUT, "/api/admin/job-posts/{id}",
                                        "/api/admin/job-posts/{id}/public-content").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/admin/job-posts/{id}/status").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/admin/job-posts/{id}").hasRole("ADMIN")
                                .anyRequest().denyAll();
                    })
                    .oauth2ResourceServer(resource -> resource
                            .bearerTokenResolver(request -> {
                                String path = request.getRequestURI().substring(request.getContextPath().length());
                                return createJob.matches(request) || apply.matches(request) || adminJobs.matches(request)
                                        || "/api/auth/me".equals(path) || google && List.of(
                                        "/api/auth/google/link", "/api/auth/google/link/attempt").contains(path)
                                        ? bearer.resolve(request) : null;
                            })
                            .authenticationEntryPoint((request, response, failure) ->
                                    problem(response, 401, "Unauthorized", "authentication_required"))
                            .jwt(config -> config.decoder(jwt.decoder()).jwtAuthenticationConverter(token -> {
                                try {
                                    var user = sessions.currentUser(UUID.fromString(token.getSubject()),
                                                    UUID.fromString(token.getClaimAsString("sid")))
                                            .orElseThrow(() -> new InvalidBearerTokenException("Inactive authentication."));
                                    return UsernamePasswordAuthenticationToken.authenticated(user, null,
                                            List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
                                } catch (DataAccessException unavailable) {
                                    throw new InvalidBearerTokenException("Authentication state could not be checked.");
                                }
                            })));
            return http.build();
        }
    }

    private static void common(HttpSecurity http, UrlBasedCorsConfigurationSource cors) {
        http.cors(config -> config.configurationSource(cors))
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(config -> config
                        .authenticationEntryPoint((request, response, failure) ->
                                problem(response, 401, "Unauthorized", "authentication_required"))
                        .accessDeniedHandler((request, response, failure) -> problem(response, 403, "Forbidden",
                                failure instanceof CsrfException ? "csrf_invalid" : "forbidden")));
    }

    private static void problem(HttpServletResponse response, int status, String title, String code) throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        if (status == 401) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentType("application/problem+json");
        response.getWriter().write(
                "{\"type\":\"about:blank\",\"status\":%d,\"title\":\"%s\",\"code\":\"%s\"}".formatted(status, title, code));
    }
}
