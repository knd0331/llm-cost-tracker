package com.tokenledger.budget;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 예산 CRUD 서비스.
 *
 * <p>활성 예산 중복 방지 전략:
 * <ol>
 *   <li>INSERT 전 활성 예산 존재 여부를 먼저 조회한다.</li>
 *   <li>동시 INSERT 로 인해 DB 유니크 인덱스 위반이 발생하면 DataIntegrityViolationException 을
 *       DuplicateActiveBudgetException 으로 변환한다.</li>
 * </ol>
 */
@Service
public class BudgetService {

    private final BudgetRepository budgetRepository;
    private final BudgetUsageRepository budgetUsageRepository;

    public BudgetService(BudgetRepository budgetRepository,
                         BudgetUsageRepository budgetUsageRepository) {
        this.budgetRepository = budgetRepository;
        this.budgetUsageRepository = budgetUsageRepository;
    }

    /**
     * 새 예산을 생성한다.
     * 동일 (scope, projectTag, period) 활성 예산이 이미 있으면 409 예외를 던진다.
     */
    @Transactional
    public Budget create(BudgetRequest request) {
        String resolvedCurrency = (request.currency() != null) ? request.currency() : "USD";

        // 사전 중복 체크 (낙관적 — 동시 충돌은 catch 로 처리)
        boolean alreadyExists = budgetRepository
                .findByScopeAndProjectTagAndPeriodAndActiveTrue(
                        request.scope(), request.projectTag(), request.period())
                .isPresent();
        if (alreadyExists) {
            throw new DuplicateActiveBudgetException(
                    request.scope(), request.projectTag(), request.period());
        }

        Budget budget = new Budget(
                request.scope(),
                request.projectTag(),
                request.period(),
                request.limitAmount(),
                resolvedCurrency
        );

        try {
            return budgetRepository.save(budget);
        } catch (DataIntegrityViolationException ex) {
            // 동시 INSERT 로 인한 유니크 인덱스 위반 → 409 변환
            throw new DuplicateActiveBudgetException(
                    request.scope(), request.projectTag(), request.period());
        }
    }

    /**
     * 모든 활성 예산 목록을 반환한다.
     */
    @Transactional(readOnly = true)
    public List<Budget> findAll() {
        return budgetRepository.findAllByActiveTrue();
    }

    /**
     * 해당 예산의 "현재 기간" 누적 사용액을 반환한다.
     *
     * <p>기간 경계는 예산 주기({@link BudgetPeriod})에 따라 계산되며, 누적·알림이 쓰는 period_start 와
     * 동일 키여야 게이지가 알림과 일치한다. 평상시(이벤트 occurredAt ≈ 현재)에는 누적이 기록한 row 와
     * 동일 row 를 읽으므로 게이지 ≡ 알림이다.
     *
     * <p>의도된 시맨틱 (게이지 = 예산 주기의 "현재 기간" 기준):
     * <ul>
     *   <li>과거 기간으로 백필된 이벤트는 그 기간 period_start 에 누적되므로 현재 기간 게이지에는
     *       포함되지 않는다. 따라서 과거 기간 알림과 현재 기간 게이지 0 이 공존할 수 있으며,
     *       이는 기간이 다른 정상 상태다.</li>
     *   <li>이제 DAILY/WEEKLY/MONTHLY/YEARLY 모두 자기 기간에 누적되므로 게이지도 주기별로 동작한다.</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public BigDecimal currentAccumulatedCost(Long budgetId) {
        return accumulatedCostAt(budgetId, OffsetDateTime.now());
    }

    /**
     * 지정 시각이 속한 기간의 누적 사용액을 반환한다 (없으면 0).
     * 기간 경계는 예산 주기에 따라 계산한다.
     * 시각을 주입 가능하게 분리하여 {@link #currentAccumulatedCost(Long)} 를 결정적으로 테스트한다.
     */
    @Transactional(readOnly = true)
    BigDecimal accumulatedCostAt(Long budgetId, OffsetDateTime at) {
        Budget budget = budgetRepository.findById(budgetId)
                .orElseThrow(() -> new BudgetNotFoundException(budgetId));
        OffsetDateTime periodStart = BudgetPeriod.fromString(budget.getPeriod()).periodStart(at);
        return budgetUsageRepository.findByBudgetIdAndPeriodStart(budgetId, periodStart)
                .map(BudgetUsage::getAccumulatedCost)
                .orElse(BigDecimal.ZERO);
    }

    /**
     * 예산 한도/통화를 부분 업데이트한다.
     * null 필드는 변경하지 않는다.
     *
     * @throws BudgetNotFoundException 해당 id 예산이 없으면 404
     */
    @Transactional
    public Budget patch(Long id, BudgetPatchRequest request) {
        Budget budget = budgetRepository.findById(id)
                .orElseThrow(() -> new BudgetNotFoundException(id));

        if (request.limitAmount() != null) {
            budget.updateLimitAmount(request.limitAmount());
        }
        if (request.currency() != null) {
            budget.updateCurrency(request.currency());
        }

        return budgetRepository.save(budget);
    }

    /**
     * 예산을 비활성(소프트 삭제)한다.
     *
     * @throws BudgetNotFoundException 해당 id 예산이 없으면 404
     */
    @Transactional
    public void deactivate(Long id) {
        Budget budget = budgetRepository.findById(id)
                .orElseThrow(() -> new BudgetNotFoundException(id));
        budget.deactivate();
        budgetRepository.save(budget);
    }
}
