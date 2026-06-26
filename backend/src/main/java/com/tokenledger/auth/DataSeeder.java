package com.tokenledger.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 애플리케이션 시작 시 시드 데이터를 멱등적으로 생성한다.
 * - ADMIN AppUser (환경변수 ADMIN_EMAIL / ADMIN_PASSWORD, 개발 기본값 포함)
 * - 활성 ApiKey 1개 (환경변수 SEED_API_KEY, 없으면 UUID 자동 생성 후 로그 출력)
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final AppUserRepository appUserRepository;
    private final ApiKeyRepository apiKeyRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed.admin-email:admin@tokenledger.local}")
    private String adminEmail;

    @Value("${app.seed.admin-password:adminpass123}")
    private String adminPassword;

    @Value("${app.seed.api-key:}")
    private String seedApiKeyRaw;

    /** 테스트/개발 환경에서 VIEWER 사용자를 시드한다 (비어 있으면 생략). */
    @Value("${app.seed.viewer-email:}")
    private String viewerEmail;

    @Value("${app.seed.viewer-password:}")
    private String viewerPassword;

    public DataSeeder(AppUserRepository appUserRepository,
                      ApiKeyRepository apiKeyRepository,
                      PasswordEncoder passwordEncoder) {
        this.appUserRepository = appUserRepository;
        this.apiKeyRepository = apiKeyRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        // ADMIN 사용자 멱등 생성
        AppUser admin = appUserRepository.findByEmail(adminEmail)
                .orElseGet(() -> {
                    AppUser user = new AppUser(
                            adminEmail,
                            passwordEncoder.encode(adminPassword),
                            "ADMIN"
                    );
                    AppUser saved = appUserRepository.save(user);
                    log.info("[Seed] ADMIN user created: {}", adminEmail);
                    return saved;
                });

        // VIEWER 사용자 멱등 생성 (app.seed.viewer-email 설정 시)
        if (viewerEmail != null && !viewerEmail.isBlank()
                && viewerPassword != null && !viewerPassword.isBlank()) {
            appUserRepository.findByEmail(viewerEmail).orElseGet(() -> {
                AppUser viewer = new AppUser(
                        viewerEmail,
                        passwordEncoder.encode(viewerPassword),
                        "VIEWER"
                );
                AppUser saved = appUserRepository.save(viewer);
                log.info("[Seed] VIEWER user created: {}", viewerEmail);
                return saved;
            });
        }

        // API 키 멱등 생성: 활성 키가 없을 때만 추가
        boolean hasActiveKey = apiKeyRepository.findAll().stream()
                .anyMatch(ApiKey::isActive);

        if (!hasActiveKey) {
            // 환경변수로 지정된 키 또는 자동 생성
            String rawKey = seedApiKeyRaw != null && !seedApiKeyRaw.isBlank()
                    ? seedApiKeyRaw
                    : UUID.randomUUID().toString().replace("-", "");

            String keyHash = sha256Hex(rawKey);
            ApiKey apiKey = new ApiKey(admin, "default-seed-key", keyHash);
            apiKeyRepository.save(apiKey);

            // 개발 환경에서 키 값을 로그로 출력 (운영에서는 환경변수로 주입)
            log.info("[Seed] Active API key created. Use this value in X-Api-Key header: {}", rawKey);
        }
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
