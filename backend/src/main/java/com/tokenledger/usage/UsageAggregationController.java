package com.tokenledger.usage;

import com.tokenledger.common.ApiErrorResponses;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 사용량 집계 조회 REST 컨트롤러.
 *
 * <p>엔드포인트:
 * <ul>
 *   <li>GET /usage       — 기간+그룹 기준 집계</li>
 *   <li>GET /usage-events — 이벤트 목록 페이지네이션</li>
 * </ul>
 */
@RestController
@Tag(name = "Analytics", description = "사용량 집계·드릴다운")
public class UsageAggregationController {

    private final UsageAggregationQueryService aggregationQueryService;
    private final UsageEventRepository usageEventRepository;

    public UsageAggregationController(
            UsageAggregationQueryService aggregationQueryService,
            UsageEventRepository usageEventRepository
    ) {
        this.aggregationQueryService = aggregationQueryService;
        this.usageEventRepository = usageEventRepository;
    }

    /**
     * 사용량 집계 조회.
     *
     * <p>{@code groupBy} 는 쉼표로 구분한 다차원 그룹을 지원한다
     * (예: {@code day,model} · {@code week,model} · {@code month,project}). 허용 값은
     * day·week·month·model·project·apiKey·user 이며, 미허용/중복/빈 차원과
     * 시간 버킷(day|week|month) 2개 이상 동시 지정은 400 으로 거부된다. 시간 버킷의
     * date 값은 버킷 시작일(week→월요일, month→1일)을 yyyy-MM-dd 로 반환한다.
     *
     * @param from    조회 시작 시각 (ISO-8601, 필수)
     * @param to      조회 종료 시각 (ISO-8601, 필수)
     * @param groupBy 그룹 기준: day · week · month · model · project · apiKey · user 의 쉼표 구분 조합 (시간 버킷 최대 1개, 기본값: day)
     * @param project 프로젝트 필터 (선택)
     * @param model   모델 필터 (선택)
     * @param tz      timezone 식별자 (기본값: Asia/Seoul)
     * @return 그룹별 집계 결과 목록
     */
    @GetMapping("/usage")
    @ApiErrorResponses
    public ResponseEntity<List<UsageAggregationRow>> getUsage(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @Parameter(description = "집계 차원. day|week|month|model|project|apiKey|user 중 쉼표로 조합 가능(시간 버킷 최대 1개). 예: week,model", example = "day,model")
            @RequestParam(defaultValue = "day") String groupBy,
            @RequestParam(required = false) String project,
            @RequestParam(required = false) String model,
            @RequestParam(defaultValue = "Asia/Seoul") String tz
    ) {
        // groupBy 문자열 → 차원 리스트 변환 (미허용/중복/빈값: 400)
        // from<=to · tz 등 범위/값 검증은 서비스 계층에서 일괄 수행한다(컨트롤러는 얇게).
        List<UsageAggregationGroupBy> dimensions = UsageAggregationGroupBy.parseList(groupBy);

        List<UsageAggregationRow> result =
                aggregationQueryService.aggregate(from, to, dimensions, project, model, tz);

        return ResponseEntity.ok(result);
    }

    /**
     * 이벤트 목록 페이지네이션 조회.
     * 기본 정렬: occurred_at DESC, 페이지 크기: 20.
     *
     * <p>PostgreSQL JDBC 드라이버가 untyped null 파라미터를 거부하므로
     * null 여부에 따라 적절한 파인더 메서드로 분기한다.
     *
     * @param project  프로젝트 필터 (선택)
     * @param from     시작 시각 필터 (선택)
     * @param to       종료 시각 필터 (선택)
     * @param pageable Spring Pageable (page, size, sort)
     * @return 페이지 봉투 (content + 페이지 메타데이터)
     */
    @GetMapping("/usage-events")
    @ApiErrorResponses
    public ResponseEntity<Page<UsageEventResponse>> listEvents(
            @RequestParam(required = false) String project,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @PageableDefault(size = 20, sort = "occurredAt", direction = Sort.Direction.DESC)
            Pageable pageable
    ) {
        // null 파라미터 조합에 따라 파인더 분기 (PostgreSQL null 타입 추론 문제 우회)
        Page<UsageEvent> page;
        boolean hasProject = project != null;
        boolean hasRange = from != null && to != null;

        if (hasProject && hasRange) {
            page = usageEventRepository.findByProjectTagAndOccurredAtBetween(project, from, to, pageable);
        } else if (hasProject) {
            page = usageEventRepository.findByProjectTag(project, pageable);
        } else if (hasRange) {
            page = usageEventRepository.findByOccurredAtBetween(from, to, pageable);
        } else {
            page = usageEventRepository.findAll(pageable);
        }

        Page<UsageEventResponse> response = page.map(UsageEventResponse::from);
        return ResponseEntity.ok(response);
    }
}
