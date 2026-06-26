package com.tokenledger.budget;

import com.tokenledger.common.ApiErrorResponses;
import com.tokenledger.common.GlobalExceptionHandler;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 예산 CRUD REST 컨트롤러.
 * 조회는 인증 필요(VIEWER 이상), 생성·수정·삭제는 ADMIN 전용 (SecurityConfig).
 */
@RestController
@RequestMapping("/budgets")
@Tag(name = "Budgets", description = "예산·예측")
public class BudgetController {

    private final BudgetService budgetService;
    private final BudgetForecastService budgetForecastService;

    public BudgetController(BudgetService budgetService,
                           BudgetForecastService budgetForecastService) {
        this.budgetService = budgetService;
        this.budgetForecastService = budgetForecastService;
    }

    /**
     * 새 예산을 생성한다.
     * 동일 (scope, projectTag, period) 활성 예산 중복 시 409.
     */
    @PostMapping
    @ApiErrorResponses
    @ApiResponse(responseCode = "409", description = "중복(이미 존재)",
            content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ErrorResponse.class)))
    public ResponseEntity<BudgetResponse> create(@Valid @RequestBody BudgetRequest request) {
        Budget saved = budgetService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(BudgetResponse.from(saved));
    }

    /**
     * 모든 활성 예산 목록을 반환한다.
     * 각 예산의 현재 기간 누적 사용액을 함께 내려준다 (대시보드 소진율 게이지용).
     */
    @GetMapping
    @ApiErrorResponses
    public ResponseEntity<List<BudgetResponse>> findAll() {
        // 활성 예산 수가 적고 (budget_id, period_start) 인덱스를 타므로 대시보드 스냅샷엔 현재 구조로 충분.
        List<BudgetResponse> list = budgetService.findAll().stream()
                .map(b -> BudgetResponse.from(b, budgetService.currentAccumulatedCost(b.getId())))
                .toList();
        return ResponseEntity.ok(list);
    }

    /**
     * 모든 활성 예산의 소진율 예측(burn-rate forecast)을 반환한다.
     *
     * <p>기존 알림은 80%/100% 초과 후에야 발화하는 사후 경고지만,
     * 이 예측은 현재 페이스를 기간 종료까지 선형 투영하여 사전 경고를 가능하게 한다.
     * GET 이므로 SecurityConfig 의 anyRequest().authenticated() 에 걸려 인증된 모든 사용자가 조회 가능하다.
     */
    @GetMapping("/forecast")
    @ApiErrorResponses
    public ResponseEntity<List<BudgetForecastResponse>> forecast() {
        return ResponseEntity.ok(budgetForecastService.forecastAll());
    }

    /**
     * 예산 한도/통화를 부분 업데이트한다.
     *
     * @param id 예산 ID
     */
    @PatchMapping("/{id}")
    @ApiErrorResponses
    @ApiResponse(responseCode = "404", description = "대상 없음",
            content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ErrorResponse.class)))
    public ResponseEntity<BudgetResponse> patch(@PathVariable Long id,
                                                 @RequestBody BudgetPatchRequest request) {
        Budget updated = budgetService.patch(id, request);
        return ResponseEntity.ok(
                BudgetResponse.from(updated, budgetService.currentAccumulatedCost(updated.getId())));
    }

    /**
     * 예산을 비활성(소프트 삭제)한다.
     *
     * @param id 예산 ID
     */
    @DeleteMapping("/{id}")
    @ApiErrorResponses
    @ApiResponse(responseCode = "404", description = "대상 없음",
            content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ErrorResponse.class)))
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        budgetService.deactivate(id);
        return ResponseEntity.noContent().build();
    }
}
