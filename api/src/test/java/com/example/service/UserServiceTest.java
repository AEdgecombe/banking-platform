package com.example.service;

import com.example.platform.security.Role;
import com.example.repository.InMemoryUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserServiceTest {

    private InMemoryUserRepository users;
    private UserService service;

    @BeforeEach
    void setUp() {
        users = new InMemoryUserRepository();
        // Cost 4 instead of the default 10 keeps the tests fast; production uses the default.
        service = new UserService(users, new BCryptPasswordEncoder(4),
                Clock.fixed(Instant.parse("2026-01-01T09:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void register_createsCustomerWithLowercaseNameAndHashedPassword() {
        var user = service.register("  Ada.L ", "correct horse");

        assertThat(user.username()).isEqualTo("ada.l");
        assertThat(user.role()).isEqualTo(Role.CUSTOMER);
        assertThat(user.passwordHash()).isNotEqualTo("correct horse").startsWith("$2");
    }

    @Test
    void register_duplicateIgnoringCase_isRejected() {
        service.register("ada", "correct horse");

        assertThatThrownBy(() -> service.register("ADA", "another one"))
                .isInstanceOf(BankingException.UsernameTaken.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "has space", "semi;colon"})
    void register_rejectsBadUsernames(String username) {
        assertThatThrownBy(() -> service.register(username, "correct horse"))
                .isInstanceOfSatisfying(BankingException.InvalidRequest.class,
                        e -> assertThat(e.field()).isEqualTo("username"));
    }

    @Test
    void register_rejectsShortPassword() {
        assertThatThrownBy(() -> service.register("ada", "short"))
                .isInstanceOfSatisfying(BankingException.InvalidRequest.class,
                        e -> assertThat(e.field()).isEqualTo("password"));
    }

    @Test
    void login_withRightPassword_returnsUser() {
        var registered = service.register("ada", "correct horse");

        assertThat(service.login("Ada", "correct horse")).isEqualTo(registered);
    }

    @Test
    void login_wrongPasswordAndUnknownUser_failTheSameWay() {
        service.register("ada", "correct horse");

        assertThatThrownBy(() -> service.login("ada", "wrong password"))
                .isInstanceOf(BankingException.InvalidCredentials.class);
        assertThatThrownBy(() -> service.login("nobody", "correct horse"))
                .isInstanceOf(BankingException.InvalidCredentials.class);
    }

    @Test
    void ensureAdmin_createsOnceAndNeverChangesExistingUser() {
        assertThat(service.ensureAdmin("root", "admin password")).hasValueSatisfying(
                u -> assertThat(u.role()).isEqualTo(Role.ADMIN));

        assertThat(service.ensureAdmin("root", "different password")).isEmpty();
        assertThat(service.login("root", "admin password").role()).isEqualTo(Role.ADMIN);
    }
}
