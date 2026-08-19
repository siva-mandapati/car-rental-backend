package com.carrental.service;

import com.carrental.dto.AuthResponse;
import com.carrental.dto.ForgotPasswordRequest;
import com.carrental.dto.LoginRequest;
import com.carrental.dto.MessageResponse;
import com.carrental.dto.RegisterRequest;
import com.carrental.dto.ResetPasswordRequest;
import com.carrental.exception.EmailAlreadyExistsException;
import com.carrental.exception.InvalidCredentialsException;
import com.carrental.exception.InvalidResetTokenException;
import com.carrental.model.User;
import com.carrental.repository.UserRepository;
import com.carrental.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    @Value("${app.auth.expose-reset-token}")
    private boolean exposeResetToken;

    @Value("${app.auth.reset-token-ttl-minutes}")
    private long resetTokenTtlMinutes;

    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.getEmail());

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new EmailAlreadyExistsException("An account with this email already exists");
        }

        User user = User.builder()
                .name(request.getName().trim())
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone().trim())
                .role(User.Role.USER)
                .build();

        User savedUser;
        try {
            savedUser = userRepository.save(user);
        } catch (DuplicateKeyException e) {
            log.warn("Registration rejected, email already exists: {}", email);
            throw new EmailAlreadyExistsException("An account with this email already exists");
        }

        log.info("Registered new user {} ({})", savedUser.getId(), email);

        return AuthResponse.builder()
                .token(jwtService.generateToken(savedUser))
                .user(AuthResponse.UserInfo.fromUser(savedUser))
                .build();
    }

    public AuthResponse login(LoginRequest request) {
        String email = normalizeEmail(request.getEmail());

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, request.getPassword())
            );
        } catch (AuthenticationException e) {
            log.warn("Failed login attempt for {}: {}", email, e.getMessage());
            throw new InvalidCredentialsException("Invalid email or password");
        }

        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        return AuthResponse.builder()
                .token(jwtService.generateToken(user))
                .user(AuthResponse.UserInfo.fromUser(user))
                .build();
    }

    public AuthResponse.UserInfo currentUser(String email) {
        User user = userRepository.findByEmailIgnoreCase(normalizeEmail(email))
                .orElseThrow(() -> new InvalidCredentialsException("Session is no longer valid"));
        return AuthResponse.UserInfo.fromUser(user);
    }

    /**
     * Issues a password reset token. The response is intentionally identical whether or not the
     * email exists so the endpoint cannot be used to enumerate accounts.
     */
    public MessageResponse forgotPassword(ForgotPasswordRequest request) {
        String email = normalizeEmail(request.getEmail());
        Optional<User> maybeUser = userRepository.findByEmailIgnoreCase(email);

        MessageResponse.MessageResponseBuilder response = MessageResponse.builder()
                .message("If an account exists for that email, a password reset link has been sent.");

        if (maybeUser.isEmpty()) {
            log.info("Password reset requested for unknown email {}", email);
            return response.build();
        }

        User user = maybeUser.get();
        String token = generateResetToken();
        user.setResetTokenHash(hashToken(token));
        user.setResetTokenExpiresAt(LocalDateTime.now().plusMinutes(resetTokenTtlMinutes));
        userRepository.save(user);

        String resetLink = frontendUrl + "/reset-password?token=" + token;
        log.info("Password reset link for {}: {}", email, resetLink);

        if (exposeResetToken) {
            response.resetToken(token);
        }
        return response.build();
    }

    public MessageResponse resetPassword(ResetPasswordRequest request) {
        User user = userRepository.findByResetTokenHash(hashToken(request.getToken()))
                .orElseThrow(() -> new InvalidResetTokenException(
                        "This password reset link is invalid or has already been used"));

        if (user.getResetTokenExpiresAt() == null
                || user.getResetTokenExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidResetTokenException("This password reset link has expired");
        }

        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setResetTokenHash(null);
        user.setResetTokenExpiresAt(null);
        userRepository.save(user);

        log.info("Password reset completed for {}", user.getEmail());
        return MessageResponse.builder()
                .message("Your password has been reset. You can now sign in with your new password.")
                .build();
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    private String generateResetToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
