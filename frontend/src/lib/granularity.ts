// 시계열 집계 단위(일/주/월) 공용 헬퍼
// 토글과 3개 시계열 차트(추이·기간×모델·기간×유저)가 모두 이 모듈을 공유한다.

export type Granularity = 'day' | 'week' | 'month'

interface GranularityOption {
  value: Granularity
  label: string
}

// 세그먼트 토글 표기. 기본값은 '일'.
export const GRANULARITY_OPTIONS: GranularityOption[] = [
  { value: 'day', label: '일' },
  { value: 'week', label: '주' },
  { value: 'month', label: '월' },
]

/**
 * 단일 차원 groupBy 토큰을 단위에 맞게 만든다.
 * day → 'day' · week → 'week' · month → 'month'
 */
export function timeBucket(granularity: Granularity): Granularity {
  return granularity
}

/**
 * 단위 + 보조 차원을 콤바인한 groupBy 문자열.
 * (예: 'week' + 'model' → 'week,model')
 */
export function buildGroupBy(granularity: Granularity, dimension?: string): string {
  return dimension ? `${granularity},${dimension}` : granularity
}

/**
 * 백엔드는 모든 단위에서 버킷 시작일을 'YYYY-MM-DD'(주→월요일, 월→1일)로 반환한다.
 * 축/툴팁 라벨은 활성 단위에 따라 클라이언트에서 포맷한다.
 * - day   → 'MM/DD'
 * - week  → 'YYYY-MM-DD' (그 주 월요일 — 연도 포함해 다년 구간에서도 충돌 없음)
 * - month → 'YYYY-MM'
 */
export function formatBucketLabel(value: string, granularity: Granularity): string {
  const parts = value.split('-')
  if (parts.length !== 3) return value
  const [year, month, dayOfMonth] = parts

  switch (granularity) {
    case 'month':
      return `${year}-${month}`
    case 'week':
      // 주 라벨에 연도를 포함해 다년 구간(예: 사용자 지정 범위)에서 같은 MM-DD 주가 겹치지 않게 한다.
      return `${year}-${month}-${dayOfMonth}`
    case 'day':
    default:
      return `${month}/${dayOfMonth}`
  }
}
