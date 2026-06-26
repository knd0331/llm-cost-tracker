// 예산 CRUD 훅
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { budgetsApi } from '../api/client'
import type { BudgetCreateRequest, BudgetPatchRequest } from '../api/types'

const QUERY_KEY = ['budgets']
const FORECAST_QUERY_KEY = ['budgets', 'forecast']

export function useBudgets() {
  return useQuery({
    queryKey: QUERY_KEY,
    queryFn: budgetsApi.list,
    staleTime: 30_000,
    retry: 1,
  })
}

// 활성 예산별 소진율 예측 — 사전 경고 카드/차트용
export function useBudgetForecast() {
  return useQuery({
    queryKey: FORECAST_QUERY_KEY,
    queryFn: budgetsApi.forecast,
    staleTime: 60_000,
    retry: 1,
  })
}

export function useCreateBudget() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: BudgetCreateRequest) => budgetsApi.create(body),
    onSuccess: () => qc.invalidateQueries({ queryKey: QUERY_KEY }),
  })
}

export function usePatchBudget() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id: number; body: BudgetPatchRequest }) =>
      budgetsApi.patch(id, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: QUERY_KEY }),
  })
}

export function useDeleteBudget() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => budgetsApi.remove(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: QUERY_KEY }),
  })
}
