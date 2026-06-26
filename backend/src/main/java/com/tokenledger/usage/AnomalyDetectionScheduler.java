package com.tokenledger.usage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 비용 이상치를 주기적으로(기본: 매일 03:30 KST) 전체 재탐지한다 (기능 ②).
 *
 * <p>rollup 재계산(03:00) 이후에 돌도록 cron 을 약간 뒤로 둔다(03:30).
 * {@code app.anomaly.scheduled-enabled=false} 로 끌 수 있다(기본값 true).
 * 실패해도 애플리케이션에 영향을 주지 않도록 예외를 삼키고 로그만 남긴다.
 * (구조는 {@code UsageRollupScheduler} 를 미러링)</p>
 */
@Component
@ConditionalOnProperty(
        name = "app.anomaly.scheduled-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnomalyDetectionScheduler {

    private static final Logger log = LoggerFactory.getLogger(AnomalyDetectionScheduler.class);

    private final AnomalyDetectionService anomalyDetectionService;

    public AnomalyDetectionScheduler(AnomalyDetectionService anomalyDetectionService) {
        this.anomalyDetectionService = anomalyDetectionService;
    }

    @Scheduled(
            cron = "${app.anomaly.cron:0 30 3 * * *}",
            zone = "${app.anomaly.zone:Asia/Seoul}")
    public void scheduledDetect() {
        try {
            int detected = anomalyDetectionService.detectAll();
            log.info("[Anomaly] 스케줄 재탐지 완료: {} 건", detected);
        } catch (Exception e) {
            log.warn("[Anomaly] 스케줄 재탐지 실패 (다음 주기에 재시도): {}", e.getMessage());
        }
    }
}
