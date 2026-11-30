package com.example.repository;

import com.example.model.User;

import java.util.Optional;

public interface UserRepository {

    /** Inserts a new user. Throws if the username is taken. */
    User insert(User user);

    /** username must already be lowercase. */
    Optional<User> findByUsername(String username);
}
