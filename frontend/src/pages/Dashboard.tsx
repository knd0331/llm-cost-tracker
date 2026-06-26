// 대시보드 메인 페이지 — P6 구현
import { useState } from 'react'
import { OverviewCards } from '../components/OverviewCards'
import { DailyCostChart } from '../components/DailyCostChart'
import { ModelDonutChart } from '../components/ModelDonutChart'
import { DailyModelStackedChart } from '../components/DailyModelStackedChart'
import { DailyUserStackedChart } from '../components/DailyUserStackedChart'
import { ProjectBreakdownSection } from '../components/ProjectBreakdownSection'
import { UserKeyBreakdownSection } from '../components/UserKeyBreakdownSection'
import { BudgetSection } from '../components/BudgetSection'
import { BudgetForecastSection } from '../components/BudgetForecastSection'
import { AnomalySection } from '../components/AnomalySection'
import { AlertsTable } from '../components/AlertsTable'
import { ModelPriceSection } from '../components/ModelPriceSection'
import { FilterBar } from '../components/FilterBar'
import { GranularityToggle } from '../components/GranularityToggle'
import {
  useDailyCost,
  useCostByModel,
  useDailyModelBreakdown,
  useCostByDayUser,
  currentMonthRange,
} from '../hooks/useUsage'
import type { Granularity } from '../lib/granularity'
import { useBudgets } from '../hooks/useBudgets'

interface FilterState {
  from: string
  to: string
  project: string
}

export function Dashboard() {
  const { from: defaultFrom, to: defaultTo } = currentMonthRange()
  const [filter, setFilter] = useState<FilterState>({
    from: defaultFrom,
    to: defaultTo,
    project: '',
  })
  // 시계열 단위 — 하나의 토글이 추이·기간×모델·기간×유저 차트를 함께 제어. 기본 '일'.
  const [granularity, setGranularity] = useState<Granularity>('day')

  const queryParams = {
    from: filter.from,
    to: filter.to,
    project: filter.project || undefined,
    tz: 'Asia/Seoul',
  }

  const dailyQuery = useDailyCost(queryParams, granularity)
  const modelQuery = useCostByModel(queryParams)
  const dailyModelQuery = useDailyModelBreakdown(queryParams, granularity)
  const dailyUserQuery = useCostByDayUser(queryParams, granularity)
  const budgetQuery = useBudgets()

  // 전체 집계 (일별 데이터 합산)
  const allRows = dailyQuery.data ?? []
  const modelRows = modelQuery.data ?? []
  const budgets = budgetQuery.data ?? []

  // 미가격 이벤트 카운트 — 일별 집계 행의 unpricedCount 합산 (백엔드가 행마다 제공)
  const unpricedCount = allRows.reduce((sum, r) => sum + (r.unpricedCount ?? 0), 0)

  return (
    <main className="max-w-6xl mx-auto px-4 sm:px-6 py-8 space-y-8">
      {/* ── 필터 바 ────────────────────────────────── */}
      <FilterBar value={filter} onChange={setFilter} />

      {/* ── 개요 카드 ───────────────────────────────── */}
      <section aria-label="이번 달 개요">
        <OverviewCards
          rows={allRows}
          budgets={budgets}
          unpricedCount={unpricedCount}
          loading={dailyQuery.isLoading || budgetQuery.isLoading}
        />
      </section>

      {/* ── 시계열 단위 토글 (추이·기간×모델·기간×유저 공통) ── */}
      <div className="flex items-center justify-end">
        <GranularityToggle value={granularity} onChange={setGranularity} />
      </div>

      {/* ── 차트 영역 (2열) ─────────────────────────── */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <DailyCostChart
          rows={dailyQuery.data ?? []}
          loading={dailyQuery.isLoading}
          error={!!dailyQuery.error}
          granularity={granularity}
        />
        <ModelDonutChart
          rows={modelRows}
          loading={modelQuery.isLoading}
          error={!!modelQuery.error}
        />
      </div>

      {/* ── 기간 × 모델 비용 구성 (스택, 전폭) ─────────── */}
      <DailyModelStackedChart
        rows={dailyModelQuery.data ?? []}
        loading={dailyModelQuery.isLoading}
        error={!!dailyModelQuery.error}
        granularity={granularity}
      />

      {/* ── 기간 × 유저 비용 구성 (스택, 전폭) ────────── */}
      <DailyUserStackedChart
        rows={dailyUserQuery.data ?? []}
        loading={dailyUserQuery.isLoading}
        error={!!dailyUserQuery.error}
        granularity={granularity}
      />

      {/* ── 프로젝트별 비용 + 드릴다운 (전폭) ────────── */}
      <ProjectBreakdownSection from={filter.from} to={filter.to} tz="Asia/Seoul" />

      {/* ── 유저 → 키별 비용 귀속 (전폭) ──────────────── */}
      <UserKeyBreakdownSection from={filter.from} to={filter.to} tz="Asia/Seoul" />

      {/* ── 예산 소진율 예측 (사전 경고, 전폭) ────────── */}
      <BudgetForecastSection />

      {/* ── 비용 이상치 탐지 (통계적 급등 피드, 전폭) ──── */}
      <AnomalySection />

      {/* ── 하단 영역 (예산 + 알림 2열) ─────────────── */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <BudgetSection />
        <AlertsTable />
      </div>

      {/* ── 모델 단가 카탈로그 (전폭) ───────────────── */}
      <ModelPriceSection />
    </main>
  )
}
