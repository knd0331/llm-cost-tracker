package com.tokenledger.pricing;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 외부 카탈로그(LiteLLM)의 토큰당 단가를 우리 도메인 단위(1,000 토큰당 USD)로 변환해
 * {@code model_price} 카탈로그를 동기화한다.
 *
 * <p>핵심 변환: {@code per1k = inputCostPerToken × 1000} (scale 6, HALF_UP).
 * DECIMAL(18,6) 정밀도에 정확히 들어맞으므로 1000배 오차가 없다.</p>
 *
 * <p>"변경 시에만 삽입(insert-if-changed)" 정책: 모델의 최신 단가와 동일하면 건너뛰고,
 * 달라졌을 때만 더 최신 {@code effective_from} 으로 새 행을 추가해 가격 이력을 보존한다.
 * 비용 계산({@code CostCalculator})은 {@code findLatestPrice} 로 가장 최근 단가를 사용한다.</p>
 */
@Service
public class ModelPriceSyncService {

    private static final Logger log = LoggerFactory.getLogger(ModelPriceSyncService.class);
    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final int SCALE = 6;
    private static final String CHAT_MODE = "chat";

    private final ModelPriceRepository modelPriceRepository;
    private final ModelPriceCatalogClient catalogClient;
    /** 동기화 대상 provider 화이트리스트 (소문자). 잘못된 provider/모델 잡음을 막는다. */
    private final Set<String> allowedProviders;

    public ModelPriceSyncService(
            ModelPriceRepository modelPriceRepository,
            ModelPriceCatalogClient catalogClient,
            @Value("${app.price-sync.providers:openai,anthropic}") List<String> providers) {
        this.modelPriceRepository = modelPriceRepository;
        this.catalogClient = catalogClient;
        this.allowedProviders = providers.stream()
                .map(p -> p.trim().toLowerCase())
                .filter(p -> !p.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 외부 소스에서 카탈로그를 가져와 동기화한다 (수동 엔드포인트·스케줄러 진입점).
     * 네트워크 fetch 는 DB 트랜잭션/커넥션 밖에서 수행한다 (HTTP 왕복 동안 커넥션 점유 방지).
     */
    public SyncResult syncFromSource() {
        Map<String, JsonNode> catalog = catalogClient.fetchCatalog();
        return sync(catalog, OffsetDateTime.now());
    }

    /**
     * 주어진 카탈로그를 DB에 반영한다. 네트워크와 분리된 순수 로직이라 단위 테스트가 쉽다.
     *
     * @param catalog       모델명 → 메타데이터 노드
     * @param effectiveFrom 이번 동기화로 추가될 행의 유효 시작 시각
     */
    // 카탈로그 upsert 는 모델별 멱등이라 전체 원자성이 불필요 — 각 save 가 개별 커밋된다.
    public SyncResult sync(Map<String, JsonNode> catalog, OffsetDateTime effectiveFrom) {
        int scanned = 0;
        int inserted = 0;
        int unchanged = 0;
        int skipped = 0;

        for (Map.Entry<String, JsonNode> entry : catalog.entrySet()) {
            String model = entry.getKey();
            JsonNode node = entry.getValue();
            if (node == null || !node.isObject()) {
                continue; // sample_spec 등 비-모델 항목
            }

            String provider = node.path("litellm_provider").asText(null);
            if (provider == null || !allowedProviders.contains(provider.toLowerCase())) {
                continue;
            }
            if (!CHAT_MODE.equals(node.path("mode").asText(""))) {
                continue; // 채팅 모델만 카탈로그 대상
            }

            JsonNode inNode = node.get("input_cost_per_token");
            JsonNode outNode = node.get("output_cost_per_token");
            if (inNode == null || outNode == null || !inNode.isNumber() || !outNode.isNumber()) {
                continue;
            }

            scanned++;
            BigDecimal inputPer1k = toPer1k(inNode.decimalValue());
            BigDecimal outputPer1k = toPer1k(outNode.decimalValue());
            if (inputPer1k.signum() <= 0 && outputPer1k.signum() <= 0) {
                skipped++; // 단가 0 으로 반올림되는 항목은 의미 없음
                continue;
            }

            Optional<ModelPrice> latest =
                    modelPriceRepository.findLatestPrice(provider, model, effectiveFrom);
            boolean changed = latest.isEmpty()
                    || latest.get().getInputPricePer1k().compareTo(inputPer1k) != 0
                    || latest.get().getOutputPricePer1k().compareTo(outputPer1k) != 0;

            if (!changed) {
                unchanged++;
                continue;
            }

            modelPriceRepository.save(new ModelPrice(
                    provider, model, inputPer1k, outputPer1k, "USD", effectiveFrom));
            inserted++;
        }

        log.info("[PriceSync] providers={} scanned={} inserted={} unchanged={} skipped={}",
                allowedProviders, scanned, inserted, unchanged, skipped);
        return new SyncResult(scanned, inserted, unchanged, skipped, effectiveFrom);
    }

    /** 토큰당 USD → 1,000 토큰당 USD (scale 6, HALF_UP). */
    private static BigDecimal toPer1k(BigDecimal perToken) {
        return perToken.multiply(THOUSAND).setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** 동기화 결과 요약. */
    public record SyncResult(
            int scanned,
            int inserted,
            int unchanged,
            int skipped,
            OffsetDateTime syncedAt
    ) {}
}
