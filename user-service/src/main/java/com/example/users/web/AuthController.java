package com.example.users.web;

import com.example.users.security.TokenService;
import com.example.users.service.UserService;
import com.example.users.web.AuthModels.CredentialsRequest;
import com.example.users.web.AuthModels.LoginResponse;
import com.example.users.web.AuthModels.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService users;
    private final TokenService tokens;

    public AuthController(UserService users, TokenService tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody CredentialsRequest request) {
        return UserResponse.from(users.register(request.username(), request.password()));
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody CredentialsRequest request) {
        var user = users.login(request.username(), request.password());
        var issued = tokens.issue(user);
        return new LoginResponse(issued.token(), issued.expiresAt(), UserResponse.from(user));
    }
}
