package com.example.users.repository;

import com.example.users.model.User;

import java.util.Optional;

public interface UserRepository {

    /** Inserts a new user. Throws if the username is taken. */
    User insert(User user);

    /** username must already be lowercase. */
    Optional<User> findByUsername(String username);
}
