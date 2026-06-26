package com.tokenledger.usage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 애플리케이션 기동 직후 비용 이상치를 1회 전체 재탐지한다 (기능 ②).
 *
 * <p><b>순서 보장</b>: 이상치 탐지는 rollup 이 채워진 뒤에 돌아야 한다.
 * {@link UsageRollupStartupRunner} 는 {@code @Order(1)}, 이 러너는 {@code @Order(2)} 로
 * {@link ApplicationReadyEvent} 리스너 실행 순서를 명시한다(rollup 먼저 → anomaly 다음).
 * 데모 데이터의 급등이 부팅 시 즉시 cost_anomaly 에 반영되도록 한다.
 *
 * <p><b>슬라이스 격리</b>: 별도 {@code @Component} 이며 {@code @DataJpaTest} 슬라이스는
 * 명시 {@code @Import} 한 빈만 로드하므로 이 러너를 적재하지 않는다(슬라이스에서
 * {@link ApplicationReadyEvent} 미발생). 실패해도 부팅을 막지 않도록 예외를 삼킨다.
 *
 * <p>{@code app.anomaly.startup-enabled=false} 로 끌 수 있다(기본값 true).
 */
@Component
@Order(2)
@ConditionalOnProperty(
        name = "app.anomaly.startup-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnomalyDetectionStartupRunner {

    private static final Logger log = LoggerFactory.getLogger(AnomalyDetectionStartupRunner.class);

    private final AnomalyDetectionService anomalyDetectionService;

    public AnomalyDetectionStartupRunner(AnomalyDetectionService anomalyDetectionService) {
        this.anomalyDetectionService = anomalyDetectionService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            int detected = anomalyDetectionService.detectAll();
            log.info("[Anomaly] 기동 시 초기 이상치 탐지 완료: {} 건", detected);
        } catch (Exception e) {
            log.warn("[Anomaly] 기동 시 초기 이상치 탐지 실패 (스케줄에서 재시도): {}", e.getMessage());
        }
    }
}
