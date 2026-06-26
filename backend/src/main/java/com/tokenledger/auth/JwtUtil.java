package com.tokenledger.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 토큰 생성·검증 유틸리티.
 * HS256 알고리즘, 비밀키는 환경변수에서 주입된다.
 */
@Component
public class JwtUtil {

    // 토큰 유효 시간: 24시간
    private static final long EXPIRATION_MS = 24 * 60 * 60 * 1000L;

    private final SecretKey signingKey;

    public JwtUtil(@Value("${app.jwt.secret}") String secret) {
        // 최소 32바이트 키 요구 — 개발 기본값은 충분히 길게 설정됨
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /** AppUser 정보로 JWT를 발급한다. */
    public String generate(String email, String role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(email)
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + EXPIRATION_MS))
                .signWith(signingKey)
                .compact();
    }

    /**
     * JWT를 파싱하여 Claims를 반환한다.
     * 유효하지 않으면 JwtException을 던진다.
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /** 토큰이 유효한지 검사한다 (예외 없이 boolean 반환). */
    public boolean isValid(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
}
