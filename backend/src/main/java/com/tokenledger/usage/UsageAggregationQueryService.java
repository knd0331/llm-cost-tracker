package com.tokenledger.usage;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 사용량 집계 조회 서비스.
 * timezone 기반 일자 버킷팅과 모델·프로젝트 차원의 다차원 그룹 집계를 동적 네이티브 SQL로 처리한다.
 *
 * <p><b>인젝션 안전성:</b> groupBy 차원은 {@link UsageAggregationGroupBy} 열거형으로만
 * 매핑되어 고정 SQL 조각으로 치환되며, 사용자 입력 문자열이 SQL 에 직접 들어가지 않는다.
 * timezone·projectTag·model 등 값 파라미터는 모두 바인딩 파라미터로 전달한다.
 *
 * <p><b>집계 규칙:</b>
 * <ul>
 *   <li>totalCost: unpriced=false 인 이벤트의 cost 합계만 포함</li>
 *   <li>inputTokens / outputTokens / eventCount: unpriced 관계없이 전체 행 집계</li>
 *   <li>unpricedCount: unpriced=true 인 이벤트 수</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class UsageAggregationQueryService {

    // tz 는 :tz 바인딩 파라미터로만 SQL 에 들어가므로 주입 위험은 없다.
    // 실제 위생 게이트는 ZoneId.of(tz) 이며, 아래 목록은 보조적인 빠른 거부(defense-in-depth)일 뿐이다.
    private static final Set<String> DISALLOWED_TZ_CHARS = Set.of(";", "'", "\"", "--", "/*");

    // 태그 없는(project_tag IS NULL) 이벤트의 라벨이자 필터 센티넬.
    // groupBy=project 응답의 COALESCE 라벨과 동일하므로, 프론트가 이 값을 그대로
    // project 필터로 되돌려 보내면 'project_tag IS NULL' 로 해석한다(untagged 드릴다운).
    private static final String UNTAGGED_LABEL = "(untagged)";

    // 차원별 SELECT 슬롯 위치 (1-based ordinal; GROUP BY / ORDER BY 에서 사용)
    private static final int POS_DATE = 1;
    private static final int POS_MODEL = 2;
    private static final int POS_PROJECT = 3;
    private static final int POS_API_KEY = 4;
    private static final int POS_USER = 5;
    private static final int POS_TOTAL_COST = 6;

    // 생성자 주입 — Spring 이 트랜잭션 인지 공유 EntityManager 프록시를 주입한다.
    private final EntityManager entityManager;

    public UsageAggregationQueryService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * 단일 차원 집계 (하위호환 오버로드).
     *
     * @param from       조회 시작 시각 (inclusive)
     * @param to         조회 종료 시각 (inclusive)
     * @param groupBy    그룹 기준 (day | model | project)
     * @param projectTag 프로젝트 필터 (null 이면 전체)
     * @param tz         timezone 식별자 (groupBy=day 일 때 버킷팅 기준)
     */
    public List<UsageAggregationRow> aggregate(
            OffsetDateTime from,
            OffsetDateTime to,
            UsageAggregationGroupBy groupBy,
            String projectTag,
            String tz
    ) {
        return aggregate(from, to, List.of(groupBy), projectTag, null, tz);
    }

    /**
     * 다차원 집계.
     *
     * @param from        조회 시작 시각 (inclusive)
     * @param to          조회 종료 시각 (inclusive)
     * @param dimensions  그룹 차원 순서 리스트 (최소 1개, 중복 없음)
     * @param projectTag  프로젝트 필터 (null 이면 전체)
     * @param model       모델 필터 (null 이면 전체)
     * @param tz          timezone 식별자 (dimensions 에 day 포함 시 버킷팅 기준)
     * @return 집계 결과 목록
     */
    public List<UsageAggregationRow> aggregate(
            OffsetDateTime from,
            OffsetDateTime to,
            List<UsageAggregationGroupBy> dimensions,
            String projectTag,
            String model,
            String tz
    ) {
        if (dimensions == null || dimensions.isEmpty()) {
            throw new UsageAggregationInvalidParamException(
                    "groupBy", "groupBy 차원은 최소 1개여야 합니다.");
        }
        // 시간 버킷(day|week|month)은 상호 배타적 — 최대 1개. parseList 우회 직접 호출 방어.
        long timeBucketCount = dimensions.stream()
                .filter(UsageAggregationGroupBy::isTimeBucket)
                .count();
        if (timeBucketCount > 1) {
            throw new UsageAggregationInvalidParamException(
                    "groupBy", "groupBy 에는 시간 버킷(day|week|month)을 하나만 지정할 수 있습니다.");
        }
        if (from.isAfter(to)) {
            throw new UsageAggregationInvalidParamException(
                    "from", "from은 to보다 이전이거나 같아야 합니다.");
        }
        validateTimezone(tz);

        // 시간 버킷(day|week|month)은 parseList 에서 최대 1개로 보장되며, 있으면 :tz 바인딩이 필요하다.
        UsageAggregationGroupBy timeBucket = findTimeBucket(dimensions);
        // 센티넬 '(untagged)' → project_tag IS NULL, 그 외 비-null 값 → project_tag = :projectTag
        boolean untaggedFilter = UNTAGGED_LABEL.equals(projectTag);
        boolean projectEqualsFilter = projectTag != null && !untaggedFilter;
        boolean hasModelFilter = model != null;

        String sql = buildSql(dimensions, timeBucket, projectEqualsFilter, untaggedFilter, hasModelFilter);

        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("from", from);
        query.setParameter("to", to);
        if (timeBucket != null) {
            query.setParameter("tz", tz);
        }
        if (projectEqualsFilter) {
            query.setParameter("projectTag", projectTag);
        }
        if (hasModelFilter) {
            query.setParameter("model", model);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();

        return rows.stream()
                .map(row -> UsageAggregationRow.fromDynamicTuple(row, dimensions))
                .toList();
    }

    /**
     * 선택 차원으로부터 동적 네이티브 SQL 을 조립한다.
     * 차원은 고정 SQL 표현식으로만 치환되므로 인젝션 위험이 없다.
     */
    private String buildSql(
            List<UsageAggregationGroupBy> dimensions,
            UsageAggregationGroupBy timeBucket,
            boolean projectEqualsFilter,
            boolean untaggedFilter,
            boolean hasModelFilter
    ) {
        // 선택되지 않은 차원 슬롯은 NULL 상수로 채워 컬럼 위치를 고정한다.
        // 시간 버킷 단위('day'|'week'|'month')는 열거형 상수에서만 유래하므로 SQL 치환이 안전하다.
        // date_trunc('week') 는 월요일 시작, date_trunc('month') 는 1일 시작 버킷을 반환한다.
        String dateSlot = timeBucket != null
                ? "to_char(date_trunc('" + timeBucket.timeTruncUnit()
                        + "', occurred_at AT TIME ZONE :tz), 'YYYY-MM-DD')"
                : "NULL";
        String modelSlot = dimensions.contains(UsageAggregationGroupBy.model)
                ? "model"
                : "NULL";
        // UNTAGGED_LABEL(괄호만, 따옴표 없음)을 SQL 리터럴로 단일 출처화
        String projectSlot = dimensions.contains(UsageAggregationGroupBy.project)
                ? "COALESCE(project_tag, '" + UNTAGGED_LABEL + "')"
                : "NULL";
        // apiKey 차원은 usage_event.api_key_id 를 직접 읽는다 (조인 불필요).
        String apiKeySlot = dimensions.contains(UsageAggregationGroupBy.apiKey)
                ? "usage_event.api_key_id"
                : "NULL";
        // user 차원은 api_key 조인이 필요하므로 ak.user_id 를 읽는다.
        // 주의: 'user' 는 Postgres 예약어이므로 별칭은 user_key 로 둔다(맨 식별자 사용 금지).
        boolean usesUser = dimensions.contains(UsageAggregationGroupBy.user);
        String userSlot = usesUser ? "ak.user_id" : "NULL";

        StringBuilder sql = new StringBuilder()
                .append("SELECT ")
                .append(dateSlot).append(" AS bucket_date, ")
                .append(modelSlot).append(" AS model_key, ")
                .append(projectSlot).append(" AS project_key, ")
                .append(apiKeySlot).append(" AS api_key_key, ")
                .append(userSlot).append(" AS user_key, ")
                .append("COALESCE(SUM(CASE WHEN unpriced = false THEN cost ELSE 0 END), 0) AS total_cost, ")
                .append("COALESCE(SUM(input_tokens), 0) AS input_tokens, ")
                .append("COALESCE(SUM(output_tokens), 0) AS output_tokens, ")
                .append("COUNT(*) AS event_count, ")
                .append("COUNT(CASE WHEN unpriced = true THEN 1 END) AS unpriced_count ")
                .append("FROM usage_event ");
        // user 차원 선택 시에만 api_key 조인을 추가한다(참조 컬럼 충돌 없음 → usage_event 컬럼은 무수식어 유지).
        if (usesUser) {
            sql.append("LEFT JOIN api_key ak ON usage_event.api_key_id = ak.id ");
        }
        sql.append("WHERE occurred_at >= :from AND occurred_at <= :to");

        if (projectEqualsFilter) {
            sql.append(" AND project_tag = :projectTag");
        } else if (untaggedFilter) {
            sql.append(" AND project_tag IS NULL");
        }
        if (hasModelFilter) {
            sql.append(" AND model = :model");
        }

        sql.append(" GROUP BY ").append(groupByOrdinals(dimensions));
        sql.append(" ORDER BY ").append(orderByClause(dimensions));

        return sql.toString();
    }

    /** 선택 차원의 SELECT 슬롯 ordinal 들을 GROUP BY 절 문자열로 만든다. */
    private String groupByOrdinals(List<UsageAggregationGroupBy> dimensions) {
        List<String> ordinals = new ArrayList<>();
        for (UsageAggregationGroupBy dim : dimensions) {
            ordinals.add(String.valueOf(slotPosition(dim)));
        }
        return String.join(", ", ordinals);
    }

    /**
     * 결정적 정렬 절을 만든다: 시간 버킷(day|week|month) 선택 시 버킷 오름차순 → 비용 내림차순 → 나머지 차원 오름차순.
     */
    private String orderByClause(List<UsageAggregationGroupBy> dimensions) {
        List<String> order = new ArrayList<>();
        if (dimensions.stream().anyMatch(UsageAggregationGroupBy::isTimeBucket)) {
            order.add(POS_DATE + " ASC");
        }
        order.add(POS_TOTAL_COST + " DESC");
        if (dimensions.contains(UsageAggregationGroupBy.model)) {
            order.add(POS_MODEL + " ASC");
        }
        if (dimensions.contains(UsageAggregationGroupBy.project)) {
            order.add(POS_PROJECT + " ASC");
        }
        if (dimensions.contains(UsageAggregationGroupBy.apiKey)) {
            order.add(POS_API_KEY + " ASC");
        }
        if (dimensions.contains(UsageAggregationGroupBy.user)) {
            order.add(POS_USER + " ASC");
        }
        return String.join(", ", order);
    }

    private int slotPosition(UsageAggregationGroupBy dim) {
        return switch (dim) {
            // 모든 시간 버킷(day|week|month)은 동일한 date 슬롯을 공유한다.
            case day, week, month -> POS_DATE;
            case model -> POS_MODEL;
            case project -> POS_PROJECT;
            case apiKey -> POS_API_KEY;
            case user -> POS_USER;
        };
    }

    /**
     * 차원 리스트에서 단일 시간 버킷(day|week|month)을 찾는다.
     * parseList 에서 시간 버킷은 최대 1개로 보장되므로 첫 매치를 반환한다.
     *
     * @return 시간 버킷 차원 또는 시간 버킷이 없으면 {@code null}
     */
    private UsageAggregationGroupBy findTimeBucket(List<UsageAggregationGroupBy> dimensions) {
        return dimensions.stream()
                .filter(UsageAggregationGroupBy::isTimeBucket)
                .findFirst()
                .orElse(null);
    }

    /**
     * timezone 식별자 위생 검사.
     * SQL 인젝션에 악용될 수 있는 문자를 거부하고, java.time.ZoneId.of() 로 실제 존재 여부를 확인한다.
     */
    private void validateTimezone(String tz) {
        if (tz == null || tz.isBlank()) {
            throw new UsageAggregationInvalidParamException("tz", "tz 파라미터는 필수입니다.");
        }
        for (String forbidden : DISALLOWED_TZ_CHARS) {
            if (tz.contains(forbidden)) {
                throw new UsageAggregationInvalidParamException(
                        "tz", "유효하지 않은 timezone 식별자입니다: " + tz);
            }
        }
        try {
            java.time.ZoneId.of(tz);
        } catch (java.time.DateTimeException e) {
            throw new UsageAggregationInvalidParamException(
                    "tz", "알 수 없는 timezone 식별자입니다: " + tz);
        }
    }
}
