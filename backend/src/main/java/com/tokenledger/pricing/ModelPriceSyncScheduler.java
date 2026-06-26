package com.tokenledger.pricing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 단가 카탈로그를 주기적으로(기본: 매일 06:00 KST) 자동 동기화한다.
 *
 * <p>{@code app.price-sync.scheduled-enabled=false} 로 끌 수 있다(기본값 true).
 * 테스트 등 네트워크를 타면 안 되는 환경에서는 이 플래그를 꺼 빈 자체를 비활성화한다.
 * 실패해도 애플리케이션에 영향을 주지 않도록 예외를 삼키고 로그만 남긴다.</p>
 */
@Component
@ConditionalOnProperty(
        name = "app.price-sync.scheduled-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class ModelPriceSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(ModelPriceSyncScheduler.class);

    private final ModelPriceSyncService syncService;

    public ModelPriceSyncScheduler(ModelPriceSyncService syncService) {
        this.syncService = syncService;
    }

    @Scheduled(
            cron = "${app.price-sync.cron:0 0 6 * * *}",
            zone = "${app.price-sync.zone:Asia/Seoul}")
    public void scheduledSync() {
        try {
            ModelPriceSyncService.SyncResult result = syncService.syncFromSource();
            log.info("[PriceSync] 스케줄 동기화 완료: {}", result);
        } catch (Exception e) {
            log.warn("[PriceSync] 스케줄 동기화 실패 (다음 주기에 재시도): {}", e.getMessage());
        }
    }
}
