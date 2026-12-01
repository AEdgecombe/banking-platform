package com.example.platform.security;

import com.example.platform.web.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared by every service. Stateless JWT auth: no sessions and no cookies, so CSRF protection
 * isn't needed because a browser never sends the token on its own. Health, metrics and the
 * OpenAPI docs are open; a service adds its own open paths in banking.security.public-paths.
 * Everything else needs a valid token.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class ResourceServerConfig {

    public static final String ISSUER = "banking-api";
    public static final String ROLE_CLAIM = "role";

    private static final List<String> ALWAYS_PUBLIC = List.of(
            "/actuator/health/**", "/actuator/info", "/actuator/prometheus",
            "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
            // No user token here: InternalTokenFilter checks the service-to-service token instead.
            "/internal/**");

    /**
     * RS256 only. The key comes from, in order: an RSAPublicKey bean (user-service, which
     * holds the private key), banking.jwt.public-key, or banking.jwt.jwk-set-uri.
     */
    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, ObjectProvider<RSAPublicKey> ownKey) {
        NimbusJwtDecoder decoder;
        var local = ownKey.getIfAvailable();
        if (local != null) {
            decoder = NimbusJwtDecoder.withPublicKey(local).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        } else if (properties.hasPublicKey()) {
            decoder = NimbusJwtDecoder.withPublicKey(PemKeys.publicKey(properties.publicKey()))
                    .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        } else if (properties.hasJwkSetUri()) {
            decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri())
                    .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        } else {
            throw new IllegalStateException("Set BANKING_JWT_JWK_SET_URI (or BANKING_JWT_PUBLIC_KEY) so tokens can be checked");
        }
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, ObjectMapper json,
                            @Value("${banking.security.public-paths:}") List<String> extraPublic) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(ROLE_CLAIM);
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        AuthenticationEntryPoint unauthorized = (req, res, ex) -> writeError(json, res, HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED", "Log in and send the token as 'Authorization: Bearer <token>'");

        var open = new ArrayList<>(ALWAYS_PUBLIC);
        extraPublic.stream().map(String::strip).filter(p -> !p.isEmpty()).forEach(open::add);

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(open.toArray(String[]::new)).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(unauthorized))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((req, res, ex) -> writeError(json, res, HttpStatus.FORBIDDEN,
                                "FORBIDDEN", "You are not allowed to do that")))
                .build();
    }

    private static void writeError(ObjectMapper json, HttpServletResponse response, HttpStatus status,
                                   String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        json.writeValue(response.getOutputStream(), new ErrorResponse(code, message, null));
    }
}
