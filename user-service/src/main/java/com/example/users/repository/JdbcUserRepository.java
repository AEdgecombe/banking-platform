package com.example.users.repository;

import com.example.platform.security.Role;
import com.example.users.model.User;
import com.example.users.repository.UserRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<User> ROW_MAPPER = (rs, rowNum) -> new User(
            rs.getObject("id", UUID.class),
            rs.getString("username"),
            rs.getString("password_hash"),
            Role.valueOf(rs.getString("role")),
            rs.getObject("created_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    public JdbcUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public User insert(User user) {
        jdbc.sql("""
                        INSERT INTO users.app_user (id, username, password_hash, role, created_at)
                        VALUES (:id, :username, :passwordHash, :role, :createdAt)
                        """)
                .param("id", user.id())
                .param("username", user.username())
                .param("passwordHash", user.passwordHash())
                .param("role", user.role().name())
                .param("createdAt", user.createdAt().atOffset(ZoneOffset.UTC))
                .update();
        return user;
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return jdbc.sql("""
                        SELECT id, username, password_hash, role, created_at
                        FROM users.app_user WHERE username = :username
                        """)
                .param("username", username)
                .query(ROW_MAPPER)
                .optional();
    }
}
