package com.taskmesh.auth.controller;

import com.taskmesh.auth.dto.AuthResponse;
import com.taskmesh.auth.dto.LoginRequest;
import com.taskmesh.auth.dto.RegisterRequest;
import com.taskmesh.auth.dto.UserResponse;
import com.taskmesh.auth.service.AuthService;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Register accounts, log in for JWT tokens, and inspect profile")
public class AuthController {

    private final AuthService authService;
    private final CurrentUserProvider currentUserProvider;

    public AuthController(AuthService authService, CurrentUserProvider currentUserProvider) {
        this.authService = authService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a new user account and receive a JWT token")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate with email and password to receive a JWT token")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @GetMapping("/me")
    @Operation(summary = "Retrieve the currently authenticated user's profile")
    public ResponseEntity<UserResponse> me() {
        AuthenticatedPrincipal principal = currentUserProvider.requireCurrentPrincipal();
        return ResponseEntity.ok(authService.getUser(principal.userId()));
    }
}
