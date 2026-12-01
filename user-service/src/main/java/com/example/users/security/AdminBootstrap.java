package com.example.users.security;

import com.example.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first ADMIN from BANKING_ADMIN_USERNAME and BANKING_ADMIN_PASSWORD when both are
 * set and the username is free. Registration only ever makes customers, so this is the only way
 * an admin exists. An existing user is never changed, so a restart can't reset a password.
 */
@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserService users;
    private final String username;
    private final String password;

    AdminBootstrap(UserService users,
                   @Value("${banking.admin.username:}") String username,
                   @Value("${banking.admin.password:}") String password) {
        this.users = users;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isBlank() || password.isBlank()) {
            return;
        }
        users.ensureAdmin(username, password)
                .ifPresent(admin -> log.info("Created admin user '{}'", admin.username()));
    }
}
