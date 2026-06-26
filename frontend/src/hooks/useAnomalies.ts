// 비용 이상치 조회 훅 (기능 ②)
import { useQuery } from '@tanstack/react-query'
import { anomaliesApi } from '../api/client'
import type { CostAnomaly } from '../api/types'

// 탐지된 비용 급등 피드. 백엔드가 usage_date DESC / z_score DESC 로 정렬해 반환한다.
export function useAnomalies() {
  return useQuery<CostAnomaly[]>({
    queryKey: ['anomalies'],
    queryFn: () => anomaliesApi.list(),
    staleTime: 60_000,
    retry: 1,
  })
}
