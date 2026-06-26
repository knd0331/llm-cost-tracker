package com.tokenledger.usage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 일별 사용량 rollup 을 주기적으로(기본: 매일 03:00 KST) 전체 재계산한다.
 *
 * <p>{@code app.rollup.scheduled-enabled=false} 로 끌 수 있다(기본값 true).
 * 수집 경로와 디커플링된 갱신 경로로, 다음 주기 전까지의 staleness 는 허용한다.
 * 실패해도 애플리케이션에 영향을 주지 않도록 예외를 삼키고 로그만 남긴다.
 * (구조는 {@code ModelPriceSyncScheduler} 를 미러링)</p>
 */
@Component
@ConditionalOnProperty(
        name = "app.rollup.scheduled-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class UsageRollupScheduler {

    private static final Logger log = LoggerFactory.getLogger(UsageRollupScheduler.class);

    private final UsageRollupService rollupService;

    public UsageRollupScheduler(UsageRollupService rollupService) {
        this.rollupService = rollupService;
    }

    @Scheduled(
            cron = "${app.rollup.cron:0 0 3 * * *}",
            zone = "${app.rollup.zone:Asia/Seoul}")
    public void scheduledRecompute() {
        try {
            int rows = rollupService.recomputeAll();
            log.info("[Rollup] 스케줄 재계산 완료: {} 행", rows);
        } catch (Exception e) {
            log.warn("[Rollup] 스케줄 재계산 실패 (다음 주기에 재시도): {}", e.getMessage());
        }
    }
}
