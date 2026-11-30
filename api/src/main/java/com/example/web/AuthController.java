package com.example.web;

import com.example.security.TokenService;
import com.example.service.UserService;
import com.example.web.ApiModels.CredentialsRequest;
import com.example.web.ApiModels.LoginResponse;
import com.example.web.ApiModels.UserResponse;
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
