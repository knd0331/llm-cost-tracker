package com.tokenledger.usage;

import java.util.ArrayList;
import java.util.List;

/**
 * 집계 조회 그룹 기준 열거형.
 * GET /usage 의 groupBy 파라미터 허용 값을 정의한다.
 *
 * <p>다차원 집계는 {@code groupBy=day,model} 처럼 쉼표로 구분한 순서 있는 차원
 * 리스트로 표현하며, {@link #parseList(String)} 가 화이트리스트 검증을 수행한다.
 * 사용자 입력 문자열은 SQL 에 직접 주입되지 않고 이 열거형으로만 매핑된다.
 */
public enum UsageAggregationGroupBy {
    /** 일자(timezone 기준) 버킷팅 — date_trunc('day') */
    day("day"),
    /** 주 단위(월요일 시작) 버킷팅 — date_trunc('week') */
    week("week"),
    /** 월 단위(1일 시작) 버킷팅 — date_trunc('month') */
    month("month"),
    /** 모델 식별자 기준 그룹 */
    model(null),
    /** 프로젝트 태그 기준 그룹 */
    project(null),
    /** 비용을 발생시킨 API 키 기준 그룹 (usage_event.api_key_id) */
    apiKey(null),
    /** API 키 소유 사용자 기준 그룹 (api_key.user_id 조인) */
    user(null);

    /**
     * 시간 버킷 차원이면 Postgres {@code date_trunc} 단위('day'|'week'|'month'),
     * 비-시간 차원이면 {@code null}. 사용자 입력이 아니라 이 열거형 상수에서만 유래하므로
     * SQL 에 안전하게 치환된다.
     */
    private final String timeTruncUnit;

    UsageAggregationGroupBy(String timeTruncUnit) {
        this.timeTruncUnit = timeTruncUnit;
    }

    /** 시간 버킷 차원(day/week/month) 여부. */
    public boolean isTimeBucket() {
        return timeTruncUnit != null;
    }

    /**
     * Postgres {@code date_trunc} 단위 문자열.
     *
     * @throws IllegalStateException 시간 버킷이 아닌 차원에서 호출 시
     */
    public String timeTruncUnit() {
        if (timeTruncUnit == null) {
            throw new IllegalStateException(
                    "시간 버킷이 아닌 차원에는 date_trunc 단위가 없습니다: " + name());
        }
        return timeTruncUnit;
    }

    /**
     * 쉼표로 구분된 groupBy 문자열을 순서 있는 차원 리스트로 파싱한다.
     *
     * <p>허용 값(day/week/month/model/project/apiKey/user) 외, 빈 토큰, 중복 차원,
     * 그리고 시간 버킷(day/week/month) 2개 이상 동시 지정은 모두 400 으로 거부한다.
     * 반환 리스트의 순서는 입력 순서를 유지하며(합성 키·정렬에 사용), 불변이다.
     *
     * @param raw 예: "day" · "week,model" · "month,project" · "project,model"
     * @return 중복 없는 순서 있는 차원 리스트 (최소 1개, 시간 버킷 최대 1개)
     * @throws UsageAggregationInvalidParamException 빈 값·미허용 값·중복·시간 버킷 2개 이상 시
     */
    public static List<UsageAggregationGroupBy> parseList(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new UsageAggregationInvalidParamException(
                    "groupBy", "groupBy 파라미터는 비어 있을 수 없습니다.");
        }

        List<UsageAggregationGroupBy> dimensions = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                throw new UsageAggregationInvalidParamException(
                        "groupBy", "groupBy 에 빈 차원이 포함되어 있습니다: " + raw);
            }

            UsageAggregationGroupBy dimension;
            try {
                dimension = UsageAggregationGroupBy.valueOf(trimmed);
            } catch (IllegalArgumentException e) {
                throw new UsageAggregationInvalidParamException(
                        "groupBy",
                        "groupBy 는 day, week, month, model, project, apiKey, user 중 하나여야 합니다. 입력값: " + trimmed);
            }

            if (dimensions.contains(dimension)) {
                throw new UsageAggregationInvalidParamException(
                        "groupBy", "groupBy 에 중복된 차원이 있습니다: " + trimmed);
            }
            // 시간 버킷(day|week|month)은 상호 배타적이다 — 최대 1개만 허용.
            if (dimension.isTimeBucket()
                    && dimensions.stream().anyMatch(UsageAggregationGroupBy::isTimeBucket)) {
                throw new UsageAggregationInvalidParamException(
                        "groupBy",
                        "groupBy 에는 시간 버킷(day|week|month)을 하나만 지정할 수 있습니다: " + raw);
            }
            dimensions.add(dimension);
        }

        return List.copyOf(dimensions);
    }
}
