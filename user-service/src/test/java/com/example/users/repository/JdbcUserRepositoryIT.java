package com.example.users.repository;

import com.example.platform.security.Role;
import com.example.users.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real Flyway migrations against a throwaway PostgreSQL. Needs Docker. */
@JdbcTest(properties = {"spring.flyway.schemas=users", "spring.flyway.default-schema=users"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JdbcUserRepository.class)
@Testcontainers
class JdbcUserRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    JdbcUserRepository users;

    @Test
    void savesAndFindsUser() {
        var user = users.insert(User.create("ada", "hash", Role.CUSTOMER, now));

        assertThat(users.findByUsername("ada")).contains(user);
    }

    @Test
    void duplicateUsernameIsRejected() {
        users.insert(User.create("grace", "hash", Role.CUSTOMER, now));

        assertThatThrownBy(() -> users.insert(User.create("grace", "other", Role.CUSTOMER, now)))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
