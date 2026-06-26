package com.tokenledger.usage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * groupBy 파라미터 파싱(다차원·검증) 단위 테스트 — DB 불필요.
 */
class UsageAggregationGroupByTest {

    @Test
    @DisplayName("단일 차원 문자열은 1개짜리 리스트로 파싱된다")
    void parseList_singleDimension() {
        assertThat(UsageAggregationGroupBy.parseList("day"))
                .containsExactly(UsageAggregationGroupBy.day);
    }

    @Test
    @DisplayName("쉼표로 구분된 다차원은 입력 순서를 유지한 리스트로 파싱된다")
    void parseList_multiDimensionPreservesOrder() {
        assertThat(UsageAggregationGroupBy.parseList("day,model"))
                .containsExactly(UsageAggregationGroupBy.day, UsageAggregationGroupBy.model);

        assertThat(UsageAggregationGroupBy.parseList("project,model"))
                .containsExactly(UsageAggregationGroupBy.project, UsageAggregationGroupBy.model);
    }

    @Test
    @DisplayName("토큰 주변 공백은 허용된다")
    void parseList_trimsWhitespace() {
        assertThat(UsageAggregationGroupBy.parseList(" day , model "))
                .containsExactly(UsageAggregationGroupBy.day, UsageAggregationGroupBy.model);
    }

    @Test
    @DisplayName("apiKey 차원은 단일 차원으로 파싱된다 (키 귀속)")
    void parseList_apiKeyDimension() {
        assertThat(UsageAggregationGroupBy.parseList("apiKey"))
                .containsExactly(UsageAggregationGroupBy.apiKey);
    }

    @Test
    @DisplayName("user 차원은 단일 차원으로 파싱된다 (사용자 귀속)")
    void parseList_userDimension() {
        assertThat(UsageAggregationGroupBy.parseList("user"))
                .containsExactly(UsageAggregationGroupBy.user);
    }

    @Test
    @DisplayName("day,apiKey 조합은 두 차원으로 파싱된다")
    void parseList_dayAndApiKey() {
        assertThat(UsageAggregationGroupBy.parseList("day,apiKey"))
                .containsExactly(UsageAggregationGroupBy.day, UsageAggregationGroupBy.apiKey);
    }

    @Test
    @DisplayName("허용되지 않은 차원은 400(InvalidParam)으로 거부된다")
    void parseList_rejectsUnknownDimension() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("day,foo"))
                .isInstanceOf(UsageAggregationInvalidParamException.class)
                .hasMessageContaining("foo");
    }

    @Test
    @DisplayName("중복 차원은 400(InvalidParam)으로 거부된다")
    void parseList_rejectsDuplicate() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("day,day"))
                .isInstanceOf(UsageAggregationInvalidParamException.class)
                .hasMessageContaining("중복");
    }

    @Test
    @DisplayName("빈 토큰(연속 쉼표)은 400(InvalidParam)으로 거부된다")
    void parseList_rejectsEmptyToken() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("day,,model"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("null·공백 문자열은 400(InvalidParam)으로 거부된다")
    void parseList_rejectsBlank() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList(null))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("   "))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("대소문자가 다른 값은 허용되지 않는다 (프론트는 소문자 전송)")
    void parseList_isCaseSensitive() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("DAY"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("반환 리스트는 불변이다")
    void parseList_returnsImmutableList() {
        List<UsageAggregationGroupBy> dims = UsageAggregationGroupBy.parseList("day,model");
        assertThatThrownBy(() -> dims.add(UsageAggregationGroupBy.project))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // ────────────────────────────────────────────────────────────────────────
    // 시간 버킷(day|week|month) — week/month 추가 및 상호 배타 검증
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("week 차원은 단일 시간 버킷으로 파싱된다")
    void parseList_weekDimension() {
        assertThat(UsageAggregationGroupBy.parseList("week"))
                .containsExactly(UsageAggregationGroupBy.week);
    }

    @Test
    @DisplayName("month 차원은 단일 시간 버킷으로 파싱된다")
    void parseList_monthDimension() {
        assertThat(UsageAggregationGroupBy.parseList("month"))
                .containsExactly(UsageAggregationGroupBy.month);
    }

    @Test
    @DisplayName("week,model 조합은 두 차원으로 파싱된다")
    void parseList_weekAndModel() {
        assertThat(UsageAggregationGroupBy.parseList("week,model"))
                .containsExactly(UsageAggregationGroupBy.week, UsageAggregationGroupBy.model);
    }

    @Test
    @DisplayName("month,project 조합은 두 차원으로 파싱된다")
    void parseList_monthAndProject() {
        assertThat(UsageAggregationGroupBy.parseList("month,project"))
                .containsExactly(UsageAggregationGroupBy.month, UsageAggregationGroupBy.project);
    }

    @Test
    @DisplayName("day,week 처럼 시간 버킷 2개는 400(InvalidParam)으로 거부된다")
    void parseList_rejectsTwoTimeBuckets_dayWeek() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("day,week"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("week,month 처럼 시간 버킷 2개는 400(InvalidParam)으로 거부된다")
    void parseList_rejectsTwoTimeBuckets_weekMonth() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("week,month"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("day,month 처럼 시간 버킷 2개는 400(InvalidParam)으로 거부된다")
    void parseList_rejectsTwoTimeBuckets_dayMonth() {
        assertThatThrownBy(() -> UsageAggregationGroupBy.parseList("day,month"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }
}
