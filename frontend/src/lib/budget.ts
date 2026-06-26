// 예산 주기(period) 공용 표기 — 폼 드롭다운·예산 카드·소진율 예측이 동일 라벨을 공유한다.
import type { BudgetPeriod } from '../api/types'

// 주기 ↔ 한국어 라벨 (백엔드 BudgetPeriod enum 과 1:1)
export const BUDGET_PERIOD_LABELS: Record<BudgetPeriod, string> = {
  DAILY: '일',
  WEEKLY: '주',
  MONTHLY: '월',
  YEARLY: '연',
}

// 드롭다운 노출 순서 (일/주/월/연)
export const BUDGET_PERIOD_OPTIONS: BudgetPeriod[] = ['DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY']

// 미지의 값이 와도 안전하게 원문을 반환한다.
export function budgetPeriodLabel(period: string): string {
  return BUDGET_PERIOD_LABELS[period as BudgetPeriod] ?? period
}
