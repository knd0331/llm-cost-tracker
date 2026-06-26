// 알림 조회 훅
import { useQuery } from '@tanstack/react-query'
import { alertsApi } from '../api/client'

export function useAlerts() {
  return useQuery({
    queryKey: ['alerts'],
    queryFn: alertsApi.list,
    staleTime: 30_000,
    retry: 1,
  })
}
