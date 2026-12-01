package com.example.users.service;

import com.example.platform.security.Role;
import com.example.users.model.User;
import com.example.users.repository.UserRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class UserService {

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,50}");
    private static final int MIN_PASSWORD = 8;
    // BCrypt only reads the first 72 bytes, so a longer password gives a false sense of security.
    private static final int MAX_PASSWORD = 72;

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final Clock clock;
    // Checked against when the username doesn't exist, so both failures take the same time.
    private final String dummyHash;

    public UserService(UserRepository users, PasswordEncoder passwords, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.clock = clock;
        this.dummyHash = passwords.encode("not-a-real-password");
    }

    /** New users are always customers. Admins only come from {@link #ensureAdmin}. */
    @Transactional
    public User register(String username, String password) {
        return create(username, password, Role.CUSTOMER);
    }

    @Transactional(readOnly = true)
    public User login(String username, String password) {
        var user = users.findByUsername(normalise(username));
        var hash = user.map(User::passwordHash).orElse(dummyHash);
        var matches = password != null && passwords.matches(password, hash);
        if (user.isEmpty() || !matches) {
            throw new UserException.InvalidCredentials();
        }
        return user.get();
    }

    /** Creates the admin if that username is free. An existing user is left alone. */
    @Transactional
    public Optional<User> ensureAdmin(String username, String password) {
        if (users.findByUsername(normalise(username)).isPresent()) {
            return Optional.empty();
        }
        return Optional.of(create(username, password, Role.ADMIN));
    }

    private User create(String username, String password, Role role) {
        var name = normalise(username);
        if (!USERNAME.matcher(name).matches()) {
            throw new UserException.InvalidRequest("username",
                    "Username must be 3 to 50 characters: letters, digits, '.', '_' or '-'");
        }
        if (password == null || password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new UserException.InvalidRequest("password",
                    "Password must be " + MIN_PASSWORD + " to " + MAX_PASSWORD + " characters");
        }
        try {
            return users.insert(User.create(name, passwords.encode(password), role, clock.instant()));
        } catch (DuplicateKeyException e) {
            throw new UserException.UsernameTaken(name);
        }
    }

    private static String normalise(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }
}
