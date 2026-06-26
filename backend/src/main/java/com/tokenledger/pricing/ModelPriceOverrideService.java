package com.tokenledger.pricing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 관리자용 모델 단가 직접 설정 서비스.
 * PUT /model-prices/{provider}/{model} 의 멱등 업서트 로직을 담당한다.
 *
 * <p><b>멱등 전략:</b> {@code effective_from}을 <em>당일 UTC 자정</em>
 * ({@code DATE_TRUNC('day', NOW() AT TIME ZONE 'UTC')})으로 고정한다.
 * 같은 날 같은 모델에 PUT을 반복 호출해도 {@code uq_model_price_provider_model_from}
 * 제약에 의해 행 1개로 수렴(DO UPDATE)되며, 다른 날 호출하면 새 이력 행이 추가되어
 * 가격 이력이 보존된다.</p>
 */
@Service
public class ModelPriceOverrideService {

    /** ON CONFLICT (provider, model, effective_from) DO UPDATE — 멱등 upsert. */
    private static final String UPSERT_SQL = """
            INSERT INTO model_price
                (provider, model, input_price_per_1k, output_price_per_1k, currency, effective_from)
            VALUES (?, ?, ?, ?, 'USD', ?)
            ON CONFLICT (provider, model, effective_from)
            DO UPDATE SET
                input_price_per_1k  = EXCLUDED.input_price_per_1k,
                output_price_per_1k = EXCLUDED.output_price_per_1k
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ModelPriceRepository modelPriceRepository;

    public ModelPriceOverrideService(JdbcTemplate jdbcTemplate,
                                     ModelPriceRepository modelPriceRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.modelPriceRepository = modelPriceRepository;
    }

    /**
     * 지정 모델의 현재 단가를 설정 또는 교체한다 (멱등 upsert).
     *
     * <p>{@code effective_from}을 당일 UTC 자정으로 고정하여 같은 날 중복 호출을 단일 행으로
     * 수렴시킨다. 다른 날 호출하면 새 이력 행이 추가된다.</p>
     *
     * @param provider         공급자 식별자 (openai, anthropic 등)
     * @param model            모델 식별자 (gpt-4o 등)
     * @param inputPricePer1k  입력 토큰 1,000개당 USD
     * @param outputPricePer1k 출력 토큰 1,000개당 USD
     * @return 업서트 후 반영된 최신 단가 엔티티
     */
    public ModelPrice upsertCurrentPrice(String provider, String model,
                                         BigDecimal inputPricePer1k,
                                         BigDecimal outputPricePer1k) {
        OffsetDateTime todayUtc = LocalDate.now(ZoneOffset.UTC)
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC);

        jdbcTemplate.update(UPSERT_SQL, provider, model,
                inputPricePer1k, outputPricePer1k, todayUtc);

        return modelPriceRepository
                .findLatestPrice(provider, model, OffsetDateTime.now(ZoneOffset.UTC))
                .orElseThrow(() -> new IllegalStateException(
                        "업서트 후 단가를 찾을 수 없습니다: provider=%s, model=%s"
                                .formatted(provider, model)));
    }
}
