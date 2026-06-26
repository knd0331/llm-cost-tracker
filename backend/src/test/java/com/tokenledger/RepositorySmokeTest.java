package com.tokenledger;

import com.tokenledger.pricing.ModelPrice;
import com.tokenledger.pricing.ModelPriceRepository;
import com.tokenledger.usage.UsageEvent;
import com.tokenledger.usage.UsageEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 도메인 스키마 + JPA 매핑 검증 스모크 테스트.
 * Testcontainers Postgres 위에서 Flyway 마이그레이션을 실행하고
 * UsageEvent 및 ModelPrice 저장/조회를 검증한다.
 *
 * 환경 변수 TEST_DATASOURCE_URL 이 설정된 경우 외부 Postgres 를 사용한다
 * (Docker-in-Docker 가 불가능한 macOS 개발 환경 대응).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class RepositorySmokeTest {

    // 환경변수 TEST_DATASOURCE_URL 이 없을 때만 컨테이너를 시작
    @Container
    static PostgreSQLContainer<?> POSTGRES = isExternalDbConfigured()
            ? null
            : new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("tokenledger_test")
                    .withUsername("test")
                    .withPassword("test");

    private static boolean isExternalDbConfigured() {
        return System.getenv("TEST_DATASOURCE_URL") != null;
    }

    @DynamicPropertySource
    static void overrideDataSourceProperties(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv("TEST_DATASOURCE_URL");
        if (externalUrl != null) {
            // 외부 Postgres 사용 (Docker compose DB 또는 CI 환경)
            registry.add("spring.datasource.url", () -> externalUrl);
            String user = System.getenv().getOrDefault("TEST_DATASOURCE_USERNAME", "tokenledger");
            String pass = System.getenv().getOrDefault("TEST_DATASOURCE_PASSWORD", "localdevpassword");
            registry.add("spring.datasource.username", () -> user);
            registry.add("spring.datasource.password", () -> pass);
        } else if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        }
    }

    @Autowired
    private UsageEventRepository usageEventRepository;

    @Autowired
    private ModelPriceRepository modelPriceRepository;

    @Test
    @DisplayName("UsageEvent 저장 후 eventId 로 조회할 수 있어야 한다")
    void saveAndFindUsageEvent() {
        // Arrange
        OffsetDateTime now = OffsetDateTime.now();
        UsageEvent event = new UsageEvent(
                "test-event-001",
                "openai",
                "gpt-4o",
                1000L,
                500L,
                new BigDecimal("0.012500"),
                false,
                "project-alpha",
                now,
                null
        );

        // Act
        usageEventRepository.save(event);
        Optional<UsageEvent> found = usageEventRepository.findByEventId("test-event-001");

        // Assert
        assertThat(found).isPresent();
        assertThat(found.get().getProvider()).isEqualTo("openai");
        assertThat(found.get().getModel()).isEqualTo("gpt-4o");
        assertThat(found.get().getInputTokens()).isEqualTo(1000L);
        assertThat(found.get().getOutputTokens()).isEqualTo(500L);
        assertThat(found.get().getCost()).isEqualByComparingTo("0.012500");
        assertThat(found.get().isUnpriced()).isFalse();
        assertThat(found.get().getProjectTag()).isEqualTo("project-alpha");
    }

    @Test
    @DisplayName("ModelPrice 저장 후 provider+model+시각 기준으로 최신 단가를 조회할 수 있어야 한다")
    void saveAndFindModelPrice() {
        // Arrange
        OffsetDateTime effectiveFrom = OffsetDateTime.now().minusDays(1);
        ModelPrice price = new ModelPrice(
                "anthropic",
                "claude-3-5-sonnet",
                new BigDecimal("0.003000"),
                new BigDecimal("0.015000"),
                "USD",
                effectiveFrom
        );

        // Act
        modelPriceRepository.save(price);
        Optional<ModelPrice> found = modelPriceRepository.findLatestPrice(
                "anthropic", "claude-3-5-sonnet", OffsetDateTime.now());

        // Assert
        assertThat(found).isPresent();
        assertThat(found.get().getInputPricePer1k()).isEqualByComparingTo("0.003000");
        assertThat(found.get().getOutputPricePer1k()).isEqualByComparingTo("0.015000");
        assertThat(found.get().getCurrency()).isEqualTo("USD");
    }
}
