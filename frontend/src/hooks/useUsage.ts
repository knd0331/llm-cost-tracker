// 사용량 집계 조회 훅
import { useQuery } from '@tanstack/react-query'
import { usageApi } from '../api/client'
import type { UsageQueryParams } from '../api/types'
import { buildGroupBy, type Granularity } from '../lib/granularity'

// 이번 달 날짜 범위 헬퍼
// toISOString() 은 로컬 자정을 UTC 로 직렬화해 KST(+09:00)에서 하루 당겨지므로,
// 로컬 날짜 필드로 직접 YYYY-MM-DD 를 만든다 (client 에서 다시 KST 경계로 변환됨).
export function currentMonthRange(): { from: string; to: string } {
  const now = new Date()
  const fmt = (d: Date) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  const from = fmt(new Date(now.getFullYear(), now.getMonth(), 1))
  const to = fmt(new Date(now.getFullYear(), now.getMonth() + 1, 0))
  return { from, to }
}

export function useUsageSummary(params: UsageQueryParams) {
  return useQuery({
    queryKey: ['usage', 'summary', params],
    queryFn: () => usageApi.aggregate(params),
    staleTime: 60_000,
    retry: 1,
  })
}

// 기간별 비용 추이 (일/주/월). granularity 로 time-bucket 차원을 선택.
export function useDailyCost(
  params: Omit<UsageQueryParams, 'groupBy'>,
  granularity: Granularity = 'day',
) {
  return useQuery({
    queryKey: ['usage', 'daily', granularity, params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: buildGroupBy(granularity) }),
    staleTime: 60_000,
    retry: 1,
  })
}

export function useCostByModel(params: Omit<UsageQueryParams, 'groupBy'>) {
  return useQuery({
    queryKey: ['usage', 'model', params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: 'model' }),
    staleTime: 60_000,
    retry: 1,
  })
}

// 기간 × 모델 비용 구성 (스택 차트용). 그 버킷에 어떤 모델에 얼마를 썼는지.
export function useDailyModelBreakdown(
  params: Omit<UsageQueryParams, 'groupBy'>,
  granularity: Granularity = 'day',
) {
  return useQuery({
    queryKey: ['usage', 'day-model', granularity, params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: buildGroupBy(granularity, 'model') }),
    staleTime: 60_000,
    retry: 1,
  })
}

// 프로젝트별 비용 (드릴다운 진입점). project 필터를 주면 단일 프로젝트만 반환.
export function useCostByProject(params: Omit<UsageQueryParams, 'groupBy'>) {
  return useQuery({
    queryKey: ['usage', 'project', params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: 'project' }),
    staleTime: 60_000,
    retry: 1,
  })
}

// API 키별 비용 귀속 (어떤 키가 비용을 냈는지). 백엔드 groupBy=apiKey.
export function useCostByApiKey(params: Omit<UsageQueryParams, 'groupBy'>) {
  return useQuery({
    queryKey: ['usage', 'apiKey', params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: 'apiKey' }),
    staleTime: 60_000,
    retry: 1,
  })
}

// 유저별 비용 귀속 (api_key.user_id 조인 파생). 백엔드 groupBy=user.
export function useCostByUser(params: Omit<UsageQueryParams, 'groupBy'>) {
  return useQuery({
    queryKey: ['usage', 'user', params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: 'user' }),
    staleTime: 60_000,
    retry: 1,
  })
}

// 유저 → 키 계층 귀속 (groupBy=user,apiKey). 유저별로 그 유저가 보유한 키를 묶어 본다.
export function useCostByUserApiKey(params: Omit<UsageQueryParams, 'groupBy'>) {
  return useQuery({
    queryKey: ['usage', 'user-apiKey', params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: 'user,apiKey' }),
    staleTime: 60_000,
    retry: 1,
  })
}

// 기간 × 유저 비용 구성 (스택 차트용). 그 버킷에 어떤 유저가 얼마를 썼는지.
export function useCostByDayUser(
  params: Omit<UsageQueryParams, 'groupBy'>,
  granularity: Granularity = 'day',
) {
  return useQuery({
    queryKey: ['usage', 'day-user', granularity, params],
    queryFn: () => usageApi.aggregate({ ...params, groupBy: buildGroupBy(granularity, 'user') }),
    staleTime: 60_000,
    retry: 1,
  })
}
