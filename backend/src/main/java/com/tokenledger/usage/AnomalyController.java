package com.tokenledger.usage;

import com.tokenledger.common.ApiErrorResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 비용 이상치 조회/탐지 컨트롤러 (기능 ②).
 *
 * <ul>
 *   <li>GET  /usage/anomalies        — 인증된 모든 사용자, usage_date DESC / z_score DESC</li>
 *   <li>POST /usage/anomalies/detect — ADMIN 전용 수동 재탐지 (POST /usage/rollup/recompute 패턴 미러)</li>
 * </ul>
 */
@RestController
@RequestMapping("/usage/anomalies")
@Tag(name = "Anomaly Detection", description = "이상 비용 탐지")
public class AnomalyController {

    private final CostAnomalyRepository anomalyRepository;
    private final AnomalyDetectionService anomalyDetectionService;

    public AnomalyController(CostAnomalyRepository anomalyRepository,
                            AnomalyDetectionService anomalyDetectionService) {
        this.anomalyRepository = anomalyRepository;
        this.anomalyDetectionService = anomalyDetectionService;
    }

    /** 탐지된 이상치 목록 (최신 일자 → 큰 z 순). 인증된 모든 사용자 조회 가능. */
    @GetMapping
    @ApiErrorResponses
    public ResponseEntity<List<CostAnomalyResponse>> list() {
        List<CostAnomalyResponse> body = anomalyRepository
                .findAllOrderByDateAndZScoreDesc()
                .stream()
                .map(CostAnomalyResponse::from)
                .toList();
        return ResponseEntity.ok(body);
    }

    /** 이상치를 전체 재탐지하고 탐지 건수를 반환한다 (ADMIN 전용). */
    @PostMapping("/detect")
    @ApiErrorResponses
    public ResponseEntity<Map<String, Integer>> detect() {
        int detected = anomalyDetectionService.detectAll();
        return ResponseEntity.ok(Map.of("detected", detected));
    }
}
