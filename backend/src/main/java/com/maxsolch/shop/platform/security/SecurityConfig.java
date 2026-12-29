package com.maxsolch.shop.platform.security;

import com.maxsolch.shop.platform.config.AllowedOrigins;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final RateLimitFilter rateLimitFilter;
    private final List<PostAuthenticationFilter> postAuthenticationFilters;
    private final AllowedOrigins allowedOrigins;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter,
                          RateLimitFilter rateLimitFilter,
                          List<PostAuthenticationFilter> postAuthenticationFilters,
                          AllowedOrigins allowedOrigins) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.rateLimitFilter = rateLimitFilter;
        this.postAuthenticationFilters = postAuthenticationFilters;
        this.allowedOrigins = allowedOrigins;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // No (valid) token = 401, not Spring's default 403: the site refreshes its cookie
                // session on a 401 from /api/me/** and would otherwise treat the user as logged out.
                // Authenticated-but-wrong-role stays 403.
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        // Actuator: health/info are public (docker healthchecks / uptime probes);
                        // everything else (caches, metrics, env...) is ADMIN-only. Previously the
                        // rest fell through to anyRequest().authenticated(), so any CUSTOMER token
                        // could read them.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        // OpenAPI / Swagger
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Public API
                        .requestMatchers("/api/app-info").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        // Catalog schema for the Mini App (categories, brands, characteristics)
                        .requestMatchers(HttpMethod.GET, "/api/catalog/schema").permitAll()
                        // Public website catalog (filters, slugs, categories, sitemap)
                        .requestMatchers(HttpMethod.GET, "/api/public/**").permitAll()
                        // Website event journal (package C): anonymous visitors too, per-IP limited
                        .requestMatchers(HttpMethod.POST, "/api/public/analytics").permitAll()
                        // Visits from ads: the key of a visit is a random id only its browser knows
                        .requestMatchers(HttpMethod.POST, "/api/public/ads/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payment-options").permitAll()
                        // Orders placed without signing in: each is opened by its own cookie (GuestOrders.open)
                        .requestMatchers("/api/guest/**").permitAll()
                        // monobank webhook: authenticated by its X-Sign ECDSA signature, not a token
                        .requestMatchers(HttpMethod.POST, "/api/payments/mono/webhook",
                                "/api/payments/mono/webhook/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/promo-codes/preview").permitAll()
                        .requestMatchers("/api/np/**").permitAll()
                        // Private attachments: the signed, expiring link in the query string IS the
                        // authorisation (an <img> tag cannot send a bearer token). See MediaSigner.
                        .requestMatchers(HttpMethod.GET, "/api/media").permitAll()
                        // Receipt PDFs: same idea — a signed, 10-minute link (ReceiptSigner), so the
                        // Mini App's downloadFile and a plain <a href> work without a token.
                        .requestMatchers(HttpMethod.GET, "/api/receipts/file").permitAll()
                        // WebSocket handshake (STOMP auth happens in the ChannelInterceptor)
                        .requestMatchers("/ws/**").permitAll()
                        // Customer endpoints
                        .requestMatchers(HttpMethod.POST, "/api/orders").hasRole("CUSTOMER")
                        .requestMatchers("/api/me/**").hasRole("CUSTOMER")
                        // Admin endpoints are additionally guarded by @RequiredAdmin
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        // Everything else requires authentication; admin routes use @RequiredAdmin
                        .anyRequest().authenticated())
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        // After the JWT filter, once the principal is known (e.g. remembers a signed-in customer's last IP / place).
        postAuthenticationFilters.forEach(f -> http.addFilterAfter(f, UsernamePasswordAuthenticationFilter.class));

        return http.build();
    }

    /**
     * These filters are {@code @Component}s, which makes Spring Boot auto-register them in the
     * plain servlet chain on top of the security chain — they would run twice per request (and the
     * rate limiter would count every request twice). These beans opt them out of auto-registration;
     * the security chain above is the only place they run.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthFilter> jwtAuthFilterRegistration(JwtAuthFilter filter) {
        FilterRegistrationBean<JwtAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * CORS for the separately-deployed frontend (Mini App / admin web).
     * The origin list lives in {@link AllowedOrigins} so the WebSocket handshake uses the same one;
     * localhost/tunnel wildcards are added only under the dev profile.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOriginPatterns(allowedOrigins.patterns());
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // Idempotency-Key was missing, so with split origins (a local dev server against the API,
        // or a tunnel) the browser's preflight rejected every POST /api/orders — the order simply
        // never left the phone. Same-origin prod never sends a preflight, which is why it hid here.
        // Accept-Language is how the apps tell the backend which language to answer in (see
        // LocaleConfig). It is CORS-safelisted, so it would pass anyway — listed explicitly so the
        // next person changing this list does not quietly drop it, the way Idempotency-Key was.
        cfg.setAllowedHeaders(List.of(
                "Authorization", "Content-Type", "Accept", "Accept-Language", "Idempotency-Key", "If-Match",
                "ngrok-skip-browser-warning"));
        // The label PDF tells the admin how many it holds and which waybills it left out.
        cfg.setExposedHeaders(List.of("Authorization", "X-Labels-Count", "X-Labels-Skipped", "X-Dry-Run"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }
}
