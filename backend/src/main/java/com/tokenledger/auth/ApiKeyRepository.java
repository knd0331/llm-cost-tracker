package com.tokenledger.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * ApiKey 리포지토리.
 */
public interface ApiKeyRepository extends JpaRepository<ApiKey, Long> {

    Optional<ApiKey> findByKeyHashAndActiveTrue(String keyHash);
}
