package com.tokenledger.pricing;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ModelPriceSyncService 단위 테스트 — 네트워크 없이 매핑/멱등 로직만 검증한다.
 * 가장 중요한 보증: 토큰당 단가 → 1,000 토큰당 단가 × 1000 변환의 정확성(1000배 버그 방지).
 */
@ExtendWith(MockitoExtension.class)
class ModelPriceSyncServiceTest {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-06-24T00:00:00Z");

    @Mock
    ModelPriceRepository repository;

    private ModelPriceSyncService service() {
        return new ModelPriceSyncService(repository, null, List.of("openai", "anthropic"));
    }

    private ObjectNode chatModel(String provider, String inputPerToken, String outputPerToken) {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("litellm_provider", provider);
        n.put("mode", "chat");
        n.put("input_cost_per_token", new BigDecimal(inputPerToken));
        n.put("output_cost_per_token", new BigDecimal(outputPerToken));
        return n;
    }

    @Test
    @DisplayName("토큰당 단가를 1000배 하여 1K당 단가로 변환해 저장한다")
    void sync_convertsPerTokenToPer1k() {
        when(repository.findLatestPrice(eq("openai"), eq("gpt-4o"), any())).thenReturn(Optional.empty());
        Map<String, JsonNode> catalog = Map.of("gpt-4o", chatModel("openai", "0.0000025", "0.00001"));

        ModelPriceSyncService.SyncResult result = service().sync(catalog, NOW);

        ArgumentCaptor<ModelPrice> captor = ArgumentCaptor.forClass(ModelPrice.class);
        verify(repository).save(captor.capture());
        ModelPrice saved = captor.getValue();
        assertThat(saved.getProvider()).isEqualTo("openai");
        assertThat(saved.getModel()).isEqualTo("gpt-4o");
        assertThat(saved.getInputPricePer1k()).isEqualByComparingTo("0.002500");
        assertThat(saved.getOutputPricePer1k()).isEqualByComparingTo("0.010000");
        assertThat(result.inserted()).isEqualTo(1);
        assertThat(result.scanned()).isEqualTo(1);
    }

    @Test
    @DisplayName("최신 단가와 동일하면 새 행을 추가하지 않는다 (멱등)")
    void sync_skipsUnchanged() {
        ModelPrice existing = new ModelPrice("openai", "gpt-4o",
                new BigDecimal("0.002500"), new BigDecimal("0.010000"), "USD",
                OffsetDateTime.parse("2025-06-01T00:00:00Z"));
        when(repository.findLatestPrice(eq("openai"), eq("gpt-4o"), any()))
                .thenReturn(Optional.of(existing));
        Map<String, JsonNode> catalog = Map.of("gpt-4o", chatModel("openai", "0.0000025", "0.00001"));

        ModelPriceSyncService.SyncResult result = service().sync(catalog, NOW);

        verify(repository, never()).save(any());
        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(result.inserted()).isZero();
    }

    @Test
    @DisplayName("화이트리스트에 없는 provider 와 비-chat 모델은 건너뛴다")
    void sync_filtersProviderAndMode() {
        ObjectNode embedding = chatModel("openai", "0.0000001", "0");
        embedding.put("mode", "embedding");
        Map<String, JsonNode> catalog = Map.of(
                "cohere-model", chatModel("cohere", "0.000001", "0.000002"), // provider 제외
                "text-embedding-3-small", embedding                          // mode 제외
        );

        ModelPriceSyncService.SyncResult result = service().sync(catalog, NOW);

        verify(repository, never()).save(any());
        assertThat(result.scanned()).isZero();
    }
}
