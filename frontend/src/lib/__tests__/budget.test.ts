// 예산 주기 헬퍼 단위 테스트
import { describe, it, expect } from 'vitest'
import { budgetPeriodLabel, BUDGET_PERIOD_OPTIONS, BUDGET_PERIOD_LABELS } from '../budget'

describe('budgetPeriodLabel', () => {
  it('DAILY → 일', () => {
    expect(budgetPeriodLabel('DAILY')).toBe('일')
  })

  it('WEEKLY → 주', () => {
    expect(budgetPeriodLabel('WEEKLY')).toBe('주')
  })

  it('MONTHLY → 월', () => {
    expect(budgetPeriodLabel('MONTHLY')).toBe('월')
  })

  it('YEARLY → 연', () => {
    expect(budgetPeriodLabel('YEARLY')).toBe('연')
  })

  it('미지의 값은 원문 그대로 반환한다', () => {
    expect(budgetPeriodLabel('UNKNOWN')).toBe('UNKNOWN')
  })
})

describe('BUDGET_PERIOD_OPTIONS', () => {
  it('일/주/월/연 4가지 주기를 순서대로 포함한다', () => {
    expect(BUDGET_PERIOD_OPTIONS).toEqual(['DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY'])
  })
})

describe('BUDGET_PERIOD_LABELS', () => {
  it('모든 BudgetPeriod 에 대응하는 한국어 라벨을 가진다', () => {
    expect(Object.keys(BUDGET_PERIOD_LABELS)).toHaveLength(4)
  })
})
