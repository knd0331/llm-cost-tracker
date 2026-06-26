package com.tokenledger.usage;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 집계 조회 결과 한 행.
 *
 * <p>다차원 집계(day,model / project,model 등)를 지원하기 위해 선택된 차원 값을
 * 각각 {@code date} / {@code model} / {@code project} 슬롯에 담는다. 선택되지 않은
 * 차원은 {@code null} 이다. {@code key} 는 하위호환을 위해 선택 차원 값을
 * {@code '|'} 로 결합한 합성 키이며, 단일 차원 집계에서는 그 차원의 값과 동일하다.
 *
 * @param key           하위호환용 합성 키 (선택 차원 값들을 '|'로 결합; 단일 차원이면 그 값)
 * @param date          일자 버킷 (groupBy 에 day 포함 시; 그 외 null)
 * @param model         모델 식별자 (groupBy 에 model 포함 시; 그 외 null)
 * @param project       프로젝트 라벨 (groupBy 에 project 포함 시; 그 외 null, 태그 없으면 '(untagged)')
 * @param apiKey        API 키 id (groupBy 에 apiKey 포함 시; 그 외 null)
 * @param user          사용자 id (groupBy 에 user 포함 시; 그 외 null)
 * @param totalCost     가격이 있는 이벤트의 비용 합계 (unpriced=false 인 행만)
 * @param inputTokens   전체 이벤트의 입력 토큰 합계 (unpriced 포함)
 * @param outputTokens  전체 이벤트의 출력 토큰 합계 (unpriced 포함)
 * @param eventCount    전체 이벤트 수 (unpriced 포함)
 * @param unpricedCount 가격 미산정 이벤트 수
 */
public record UsageAggregationRow(
        String key,
        String date,
        String model,
        String project,
        String apiKey,
        String user,
        BigDecimal totalCost,
        long inputTokens,
        long outputTokens,
        long eventCount,
        long unpricedCount
) {
    /** 합성 키에서 차원 값이 null 일 때 사용하는 표기. */
    private static final String NULL_DIMENSION = "(none)";

    /**
     * 동적 집계 쿼리 결과 한 행({@code Object[]})과 선택 차원 순서로부터 생성한다.
     *
     * <p>튜플 컬럼 순서(고정): {@code [bucketDate, model, project, apiKey, user,
     * totalCost, inputTokens, outputTokens, eventCount, unpricedCount]}. 선택되지
     * 않은 차원 슬롯(0~4)은 {@code null} 이다. apiKey/user 슬롯은 api_key_id/user_id
     * (Number) 를 문자열로 변환한 값이다.
     *
     * @param row        네이티브 쿼리 결과 행 (10개 컬럼)
     * @param dimensions 선택된 차원 순서 (key 합성 순서 결정)
     */
    public static UsageAggregationRow fromDynamicTuple(
            Object[] row, List<UsageAggregationGroupBy> dimensions) {
        String date = row[0] != null ? row[0].toString() : null;
        String model = row[1] != null ? row[1].toString() : null;
        String project = row[2] != null ? row[2].toString() : null;
        String apiKey = row[3] != null ? row[3].toString() : null;
        String user = row[4] != null ? row[4].toString() : null;
        BigDecimal totalCost = row[5] != null
                ? new BigDecimal(row[5].toString())
                : BigDecimal.ZERO;
        long inputTokens = row[6] != null ? ((Number) row[6]).longValue() : 0L;
        long outputTokens = row[7] != null ? ((Number) row[7]).longValue() : 0L;
        long eventCount = row[8] != null ? ((Number) row[8]).longValue() : 0L;
        long unpricedCount = row[9] != null ? ((Number) row[9]).longValue() : 0L;

        String key = dimensions.stream()
                .map(dim -> switch (dim) {
                    // 모든 시간 버킷(day|week|month)은 동일한 date 슬롯 값을 사용한다.
                    case day, week, month -> date;
                    case model -> model;
                    case project -> project;
                    case apiKey -> apiKey;
                    case user -> user;
                })
                .map(value -> value != null ? value : NULL_DIMENSION)
                .collect(Collectors.joining("|"));

        return new UsageAggregationRow(
                key, date, model, project, apiKey, user,
                totalCost, inputTokens, outputTokens, eventCount, unpricedCount);
    }
}
