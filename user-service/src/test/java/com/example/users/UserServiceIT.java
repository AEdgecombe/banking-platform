package com.example.users;

import com.example.platform.security.Role;
import com.example.platform.web.ErrorResponse;
import com.example.users.web.AuthModels.LoginResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HTTP -> user-service -> PostgreSQL. Needs Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "banking.admin.username=root",
        "banking.admin.password=admin password"})
@Testcontainers
class UserServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("banking.jwt.private-key", () -> TestKeys.PRIVATE_KEY_PEM);
    }

    @Autowired
    TestRestTemplate http;

    @LocalServerPort
    int port;

    @Test
    void registerThenLogin_tokenVerifiesAgainstPublishedKeysOnly() {
        var username = "user" + UUID.randomUUID().toString().substring(0, 8);
        var registered = http.postForEntity("/api/auth/register",
                Map.of("username", username, "password", "correct horse"), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var login = http.postForEntity("/api/auth/login",
                Map.of("username", username, "password", "correct horse"), LoginResponse.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);

        // What account-service does: fetch the JWKS and check the token with nothing else.
        var decoder = NimbusJwtDecoder.withJwkSetUri("http://localhost:" + port + "/.well-known/jwks.json")
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        var jwt = decoder.decode(login.getBody().token());
        assertThat(jwt.getSubject()).isEqualTo(login.getBody().user().id().toString());
        assertThat(jwt.getClaimAsString("role")).isEqualTo("CUSTOMER");
    }

    @Test
    void jwksHasNoPrivateKeyMaterial() {
        var body = http.getForObject("/.well-known/jwks.json", String.class);

        assertThat(body).contains("\"kty\":\"RSA\"").contains("\"n\":").doesNotContain("\"d\":").doesNotContain("\"p\":");
    }

    @Test
    void duplicateUsername_is409() {
        var credentials = Map.of("username", "dup" + UUID.randomUUID().toString().substring(0, 8),
                "password", "correct horse");
        http.postForEntity("/api/auth/register", credentials, Map.class);

        var again = http.postForEntity("/api/auth/register", credentials, ErrorResponse.class);

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getBody().code()).isEqualTo("USERNAME_TAKEN");
    }

    @Test
    void wrongPassword_is401WithCode() {
        var response = http.postForEntity("/api/auth/login",
                Map.of("username", "nobody-here", "password", "wrong horse"), ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().code()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void bootstrapAdminCanLogIn() {
        var response = http.postForEntity("/api/auth/login",
                Map.of("username", "root", "password", "admin password"), LoginResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().user().role()).isEqualTo(Role.ADMIN);
    }
}
