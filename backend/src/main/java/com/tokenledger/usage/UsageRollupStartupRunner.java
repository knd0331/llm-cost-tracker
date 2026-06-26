package com.tokenledger.usage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 애플리케이션 기동 직후 일별 rollup 을 1회 전체 재계산한다.
 *
 * <p>데모 데이터가 부팅 시 즉시 사전계산 테이블에 반영되도록 한다.
 * {@code app.rollup.startup-enabled=false} 로 끌 수 있다(기본값 true).
 *
 * <p><b>슬라이스 격리:</b> 이 빈은 별도 {@code @Component} 이며 {@code @DataJpaTest} 슬라이스는
 * 명시 {@code @Import} 한 빈만 로드하므로 이 러너를 적재하지 않는다. 또한 슬라이스에서는
 * {@link ApplicationReadyEvent} 가 발생하지 않으므로 테스트 시드와 간섭하지 않는다.
 * 실패해도 부팅을 막지 않도록 예외를 삼키고 로그만 남긴다.</p>
 */
@Component
@Order(1)
@ConditionalOnProperty(
        name = "app.rollup.startup-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class UsageRollupStartupRunner {

    private static final Logger log = LoggerFactory.getLogger(UsageRollupStartupRunner.class);

    private final UsageRollupService rollupService;

    public UsageRollupStartupRunner(UsageRollupService rollupService) {
        this.rollupService = rollupService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            int rows = rollupService.recomputeAll();
            log.info("[Rollup] 기동 시 초기 재계산 완료: {} 행", rows);
        } catch (Exception e) {
            log.warn("[Rollup] 기동 시 초기 재계산 실패 (스케줄에서 재시도): {}", e.getMessage());
        }
    }
}
