package com.tokenledger.auth;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * 수집 클라이언트 API 키 엔티티.
 * api_key 테이블에 매핑된다.
 */
@Entity
@Table(name = "api_key")
public class ApiKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 소유 사용자 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;

    /** 키 식별 레이블 */
    @Column(name = "label", nullable = false, length = 100)
    private String label;

    /** SHA-256 해시값 — 원문 불보관 */
    @Column(name = "key_hash", nullable = false, unique = true, length = 255)
    private String keyHash;

    /** 활성화 여부 */
    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ApiKey() {}

    public ApiKey(AppUser user, String label, String keyHash) {
        this.user = user;
        this.label = label;
        this.keyHash = keyHash;
    }

    public Long getId() { return id; }
    public AppUser getUser() { return user; }
    public String getLabel() { return label; }
    public String getKeyHash() { return keyHash; }
    public boolean isActive() { return active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
