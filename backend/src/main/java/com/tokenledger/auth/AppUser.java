package com.tokenledger.auth;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * 인증 사용자 엔티티.
 * app_user 테이블에 매핑된다.
 */
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 로그인 이메일 (유니크) */
    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    /** SHA-256 등으로 해시된 비밀번호 — 원문 비저장 */
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    /** 역할: ADMIN | VIEWER */
    @Column(name = "role", nullable = false, length = 50)
    private String role = "VIEWER";

    @Column(name = "created_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected AppUser() {}

    public AppUser(String email, String passwordHash, String role) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    /** 비밀번호 재설정 (테스트 픽스처 또는 관리자 기능에서 사용). */
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    @PreUpdate
    void onUpdate() { this.updatedAt = OffsetDateTime.now(); }
}
