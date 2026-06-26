package com.tokenledger.usage;

import com.tokenledger.budget.BudgetAccumulationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 사용량 이벤트 수집 서비스.
 * eventId UNIQUE 제약을 활용한 멱등 처리와 서버측 비용 산정을 담당한다.
 *
 * <p>신규 priced 이벤트(saved=true && unpriced=false)에 한해
 * {@link BudgetAccumulationService#accumulate}를 호출하여 예산 누적 및 알림 평가를 수행한다.
 * 중복 이벤트(saved=false)와 unpriced 이벤트는 누적 대상에서 제외한다.
 */
@Service
public class UsageEventService {

    private final UsageEventRepository usageEventRepository;
    private final CostCalculator costCalculator;
    private final BudgetAccumulationService budgetAccumulationService;

    public UsageEventService(UsageEventRepository usageEventRepository,
                             CostCalculator costCalculator,
                             BudgetAccumulationService budgetAccumulationService) {
        this.usageEventRepository = usageEventRepository;
        this.costCalculator = costCalculator;
        this.budgetAccumulationService = budgetAccumulationService;
    }

    /**
     * 사용량 이벤트를 수집한다.
     *
     * <p>멱등 처리 전략:
     * <ol>
     *   <li>eventId 로 기존 행을 먼저 조회 (check-then-insert)</li>
     *   <li>이미 존재하면 기존 행을 반환 (HTTP 200, 비용 이중 계상 없음)</li>
     *   <li>존재하지 않으면 INSERT 시도 — 동시 요청으로 UNIQUE 위반 발생 시
     *       DataIntegrityViolationException 을 잡아 기존 행을 반환</li>
     * </ol>
     *
     * <p>예산 누적: 신규 priced 이벤트에 한해 BudgetAccumulationService 를 호출한다.
     * 중복/unpriced 이벤트는 누적하지 않는다.
     * accumulate 내부의 Alert UNIQUE 충돌은 BudgetAccumulationService 에서 처리한다.
     *
     * @param apiKeyId 인증된 API 키 id (귀속 정보; 미인증/레거시 경로는 null)
     * @return 저장 결과 (saved=true: 신규 201, saved=false: 중복 200)
     */
    @Transactional
    public IngestResult ingest(UsageEventRequest request, Long apiKeyId) {
        // 1단계: 기존 이벤트 조회 (check-then-insert)
        Optional<UsageEvent> existing = usageEventRepository.findByEventId(request.eventId());
        if (existing.isPresent()) {
            return new IngestResult(existing.get(), false);
        }

        // 2단계: 비용 산정
        BigDecimal cost;
        boolean unpriced;

        if (request.costOverride() != null) {
            // 클라이언트 제공 비용 오버라이드 사용
            cost = request.costOverride();
            unpriced = false;
        } else {
            CostCalculator.CostResult result = costCalculator.calculate(
                    request.provider(), request.model(),
                    request.inputTokens(), request.outputTokens(),
                    request.occurredAt()
            );
            cost = result.cost();
            unpriced = result.unpriced();
        }

        // 3단계: INSERT 시도 — 동시 중복 시 catch DataIntegrityViolationException
        // 주의: 이 catch 는 UsageEvent UNIQUE(event_id) 위반만 대상으로 한다.
        //       Alert UNIQUE 위반은 BudgetAccumulationService.tryInsertAlert 에서 별도 처리한다.
        UsageEvent event = new UsageEvent(
                request.eventId(),
                request.provider(),
                request.model(),
                request.inputTokens(),
                request.outputTokens(),
                cost,
                unpriced,
                request.projectTag(),
                request.occurredAt(),
                apiKeyId
        );

        UsageEvent saved;
        boolean isNewEvent;
        try {
            saved = usageEventRepository.save(event);
            isNewEvent = true;
        } catch (DataIntegrityViolationException ex) {
            // 동시 INSERT 로 인한 UsageEvent UNIQUE 위반 — 기존 행을 조회하여 반환
            return usageEventRepository.findByEventId(request.eventId())
                    .map(e -> new IngestResult(e, false))
                    .orElseThrow(() -> ex); // 예상 외 상황이면 원 예외 재throw
        }

        // 4단계: 신규 priced 이벤트에만 예산 누적 수행
        // unpriced=true 인 이벤트(cost=0)는 누적 대상에서 제외한다.
        if (isNewEvent && !unpriced) {
            budgetAccumulationService.accumulate(cost, request.projectTag(), request.occurredAt());
        }

        return new IngestResult(saved, true);
    }

    /**
     * 수집 결과 값 객체.
     *
     * @param event  저장되거나 기존에 존재하는 UsageEvent
     * @param saved  true=신규 생성(201), false=기존 중복(200)
     */
    public record IngestResult(UsageEvent event, boolean saved) {}
}
