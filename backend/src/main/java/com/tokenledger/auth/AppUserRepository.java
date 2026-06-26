package com.tokenledger.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * AppUser 애그리게이트 루트 리포지토리.
 */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmail(String email);
}
