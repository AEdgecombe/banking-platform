package com.example.users.repository;

import com.example.users.model.User;
import org.springframework.dao.DuplicateKeyException;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Test double for service unit tests. */
public class InMemoryUserRepository implements UserRepository {

    private final Map<String, User> byUsername = new ConcurrentHashMap<>();

    @Override
    public User insert(User user) {
        if (byUsername.putIfAbsent(user.username(), user) != null) {
            throw new DuplicateKeyException("username taken: " + user.username());
        }
        return user;
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return Optional.ofNullable(byUsername.get(username));
    }
}
