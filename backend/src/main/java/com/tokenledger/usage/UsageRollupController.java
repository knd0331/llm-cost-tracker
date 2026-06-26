package com.tokenledger.usage;

import com.tokenledger.common.ApiErrorResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 일별 사용량 rollup 수동 재계산 컨트롤러.
 * POST /usage/rollup/recompute — ADMIN 전용 전체 재계산 트리거.
 * (단가 동기화의 POST /model-prices/sync 와 동일한 ADMIN 운영 엔드포인트 패턴)
 */
@RestController
@RequestMapping("/usage/rollup")
@Tag(name = "Analytics", description = "사용량 집계·드릴다운")
public class UsageRollupController {

    private final UsageRollupService rollupService;

    public UsageRollupController(UsageRollupService rollupService) {
        this.rollupService = rollupService;
    }

    /** 일별 rollup 을 전체 재계산하고 삽입된 행 수를 반환한다 (ADMIN 전용). */
    @PostMapping("/recompute")
    @ApiErrorResponses
    public ResponseEntity<Map<String, Integer>> recompute() {
        int recomputed = rollupService.recomputeAll();
        return ResponseEntity.ok(Map.of("recomputed", recomputed));
    }
}
