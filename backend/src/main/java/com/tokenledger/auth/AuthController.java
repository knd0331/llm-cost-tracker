package com.tokenledger.auth;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 인증 컨트롤러.
 * POST /auth/login — 이메일/비밀번호로 JWT를 발급한다.
 */
@RestController
@RequestMapping("/auth")
@Tag(name = "Auth", description = "인증/로그인")
public class AuthController {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthController(AppUserRepository appUserRepository,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    /** 로그인 요청 DTO */
    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    /** 로그인 성공 시 JWT 응답 DTO */
    public record LoginResponse(String token, String role) {}

    /**
     * 이메일·비밀번호 검증 후 JWT를 반환한다.
     * 자격증명이 유효하지 않으면 401을 반환한다.
     */
    @PostMapping("/login")
    @SecurityRequirements({})
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        return appUserRepository.findByEmail(request.email())
                .filter(user -> passwordEncoder.matches(request.password(), user.getPasswordHash()))
                .map(user -> {
                    String token = jwtUtil.generate(user.getEmail(), user.getRole());
                    return ResponseEntity.ok((Object) new LoginResponse(token, user.getRole()));
                })
                .orElse(ResponseEntity.status(401).body(
                        Map.of("status", 401, "error", "Unauthorized",
                               "message", "Invalid email or password")
                ));
    }
}
