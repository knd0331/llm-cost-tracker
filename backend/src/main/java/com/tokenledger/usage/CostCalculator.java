package com.tokenledger.usage;

import com.tokenledger.pricing.ModelPrice;
import com.tokenledger.pricing.ModelPriceRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 서버측 비용 산정 컴포넌트.
 * cost = inputTokens/1000 * inputPricePer1K + outputTokens/1000 * outputPricePer1K
 * scale=6, RoundingMode.HALF_UP 적용.
 */
@Component
public class CostCalculator {

    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final int SCALE = 6;

    private final ModelPriceRepository modelPriceRepository;

    public CostCalculator(ModelPriceRepository modelPriceRepository) {
        this.modelPriceRepository = modelPriceRepository;
    }

    /**
     * 비용 산정 결과를 담는 값 객체.
     *
     * @param cost      산정된 비용 (단가 없으면 BigDecimal.ZERO)
     * @param unpriced  단가를 찾지 못한 경우 true
     */
    public record CostResult(BigDecimal cost, boolean unpriced) {}

    /**
     * occurredAt 기준으로 가장 최근 유효 단가를 조회하여 비용을 산정한다.
     * 단가가 없으면 cost=ZERO, unpriced=true 를 반환한다.
     */
    public CostResult calculate(String provider, String model,
                                long inputTokens, long outputTokens,
                                OffsetDateTime occurredAt) {
        Optional<ModelPrice> priceOpt = modelPriceRepository.findLatestPrice(provider, model, occurredAt);

        if (priceOpt.isEmpty()) {
            return new CostResult(BigDecimal.ZERO, true);
        }

        ModelPrice price = priceOpt.get();
        BigDecimal inputCost = BigDecimal.valueOf(inputTokens)
                .divide(THOUSAND, SCALE, RoundingMode.HALF_UP)
                .multiply(price.getInputPricePer1k());
        BigDecimal outputCost = BigDecimal.valueOf(outputTokens)
                .divide(THOUSAND, SCALE, RoundingMode.HALF_UP)
                .multiply(price.getOutputPricePer1k());

        BigDecimal total = inputCost.add(outputCost)
                .setScale(SCALE, RoundingMode.HALF_UP);

        return new CostResult(total, false);
    }
}
