package com.tokenledger.alert;

import com.tokenledger.common.ApiErrorResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 예산 알림 조회 REST 컨트롤러.
 * GET /alerts — 최신순 전체 목록. 인증 필요(VIEWER 이상).
 */
@RestController
@RequestMapping("/alerts")
@Tag(name = "Alerts", description = "예산 알림")
public class AlertController {

    private final AlertRepository alertRepository;

    public AlertController(AlertRepository alertRepository) {
        this.alertRepository = alertRepository;
    }

    /**
     * 전체 알림 목록을 최신순으로 반환한다.
     */
    @GetMapping
    @ApiErrorResponses
    public ResponseEntity<List<AlertResponse>> findAll() {
        List<AlertResponse> list = alertRepository.findAllByOrderByFiredAtDesc().stream()
                .map(AlertResponse::from)
                .toList();
        return ResponseEntity.ok(list);
    }
}
