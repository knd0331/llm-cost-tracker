package com.tokenledger.pricing;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 외부 단가 카탈로그(LiteLLM)에서 모델별 토큰 단가를 가져온다.
 *
 * <p>소스: {@code model_prices_and_context_window.json} — 모델명을 키로 하는 평면 JSON.
 * 각 값에 {@code input_cost_per_token} / {@code output_cost_per_token}(토큰당 USD),
 * {@code litellm_provider}, {@code mode} 등이 들어있다.</p>
 *
 * <p>네트워크 호출은 이 클래스에만 격리되어 있어, 동기화 로직({@link ModelPriceSyncService})은
 * 카탈로그 맵만 받아 순수하게 테스트할 수 있다.</p>
 */
@Component
public class ModelPriceCatalogClient {

    /** 부동소수 단가를 BigDecimal 로 정확히 보존 (double 변환 오차 방지). */
    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private final RestClient restClient = RestClient.builder().build();
    private final String sourceUrl;

    public ModelPriceCatalogClient(
            @Value("${app.price-sync.source-url:"
                    + "https://raw.githubusercontent.com/BerriAI/litellm/main/model_prices_and_context_window.json}")
            String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    /**
     * 카탈로그를 내려받아 {@code 모델명 → 메타데이터 노드} 맵으로 반환한다.
     *
     * @throws ModelPriceSyncException 네트워크 실패 또는 JSON 파싱 실패 시
     */
    public Map<String, JsonNode> fetchCatalog() {
        try {
            String body = restClient.get()
                    .uri(sourceUrl)
                    .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN)
                    .retrieve()
                    .body(String.class);

            if (body == null || body.isBlank()) {
                throw new ModelPriceSyncException("단가 카탈로그 응답이 비어 있습니다: " + sourceUrl);
            }

            JsonNode root = mapper.readTree(body);
            Map<String, JsonNode> catalog = new LinkedHashMap<>();
            root.fields().forEachRemaining(e -> catalog.put(e.getKey(), e.getValue()));
            return catalog;
        } catch (ModelPriceSyncException e) {
            throw e;
        } catch (Exception e) {
            throw new ModelPriceSyncException("단가 카탈로그 동기화 실패: " + e.getMessage(), e);
        }
    }
}
