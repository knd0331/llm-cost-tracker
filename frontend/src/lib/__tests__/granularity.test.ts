// 시계열 집계 단위 헬퍼 단위 테스트
import { describe, it, expect } from 'vitest'
import { buildGroupBy, formatBucketLabel, timeBucket, GRANULARITY_OPTIONS } from '../granularity'

describe('timeBucket', () => {
  it('단위를 그대로 반환한다', () => {
    expect(timeBucket('day')).toBe('day')
    expect(timeBucket('week')).toBe('week')
    expect(timeBucket('month')).toBe('month')
  })
})

describe('buildGroupBy', () => {
  it('보조 차원 없이 단위만 반환한다', () => {
    expect(buildGroupBy('day')).toBe('day')
    expect(buildGroupBy('week')).toBe('week')
  })

  it('보조 차원이 있으면 콤마로 결합한다', () => {
    expect(buildGroupBy('week', 'model')).toBe('week,model')
    expect(buildGroupBy('month', 'project')).toBe('month,project')
  })

  it('undefined 차원은 단위만 반환한다', () => {
    expect(buildGroupBy('day', undefined)).toBe('day')
  })
})

describe('formatBucketLabel', () => {
  it('day — MM/DD 형식을 반환한다', () => {
    expect(formatBucketLabel('2024-06-15', 'day')).toBe('06/15')
  })

  it('week — YYYY-MM-DD 연도 포함 형식을 반환한다', () => {
    expect(formatBucketLabel('2024-06-10', 'week')).toBe('2024-06-10')
  })

  it('month — YYYY-MM 형식을 반환한다', () => {
    expect(formatBucketLabel('2024-06-01', 'month')).toBe('2024-06')
  })

  it('유효하지 않은 날짜 문자열은 원문을 반환한다', () => {
    expect(formatBucketLabel('invalid', 'day')).toBe('invalid')
  })
})

describe('GRANULARITY_OPTIONS', () => {
  it('day·week·month 세 가지 옵션을 포함한다', () => {
    const values = GRANULARITY_OPTIONS.map((o) => o.value)
    expect(values).toEqual(['day', 'week', 'month'])
  })
})
