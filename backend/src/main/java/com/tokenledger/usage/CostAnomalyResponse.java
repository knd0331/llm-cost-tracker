package com.tokenledger.usage;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 비용 이상치 응답 DTO (기능 ②).
 *
 * <p>record 불변 타입. JSON 필드명은 Jackson 기본(camelCase)을 따른다.
 *
 * @param usageDate  급등 일자 (UTC)
 * @param scope      GLOBAL | PROJECT | MODEL
 * @param scopeKey   project_tag 또는 model (GLOBAL 이면 null)
 * @param observed   관측 비용
 * @param baseline   trailing-window 평균
 * @param zScore     z-score
 * @param detectedAt 탐지 시각
 */
public record CostAnomalyResponse(
        LocalDate usageDate,
        String scope,
        String scopeKey,
        BigDecimal observed,
        BigDecimal baseline,
        BigDecimal zScore,
        OffsetDateTime detectedAt
) {
    /** 엔티티로부터 응답 DTO 를 생성한다. */
    public static CostAnomalyResponse from(CostAnomaly anomaly) {
        return new CostAnomalyResponse(
                anomaly.getUsageDate(),
                anomaly.getScope(),
                anomaly.getScopeKey(),
                anomaly.getObserved(),
                anomaly.getBaseline(),
                anomaly.getZScore(),
                anomaly.getDetectedAt()
        );
    }
}
