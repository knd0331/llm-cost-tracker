package com.tokenledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * TokenLedger 애플리케이션 진입점.
 * LLM API 사용량·비용 추적 + 예산 알림 서비스.
 *
 * <p>{@link EnableScheduling}: 단가 카탈로그 자동 동기화 스케줄러(ModelPriceSyncScheduler)를 구동한다.</p>
 */
@SpringBootApplication
@EnableScheduling
public class TokenLedgerApplication {

    public static void main(String[] args) {
        SpringApplication.run(TokenLedgerApplication.class, args);
    }
}
