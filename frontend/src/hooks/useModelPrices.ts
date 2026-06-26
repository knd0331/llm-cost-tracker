// 모델 단가 조회 + 수동 등록 + 자동 동기화 훅
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { modelPricesApi } from '../api/client'
import type { ModelPriceCreateRequest } from '../api/types'

const QUERY_KEY = ['model-prices']

export function useModelPrices() {
  return useQuery({
    queryKey: QUERY_KEY,
    queryFn: modelPricesApi.list,
    staleTime: 60_000,
    retry: 1,
  })
}

export function useCreateModelPrice() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: ModelPriceCreateRequest) => modelPricesApi.create(body),
    onSuccess: () => qc.invalidateQueries({ queryKey: QUERY_KEY }),
  })
}

export function useSyncModelPrices() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => modelPricesApi.sync(),
    onSuccess: () => qc.invalidateQueries({ queryKey: QUERY_KEY }),
  })
}
