// 모델 단가 카탈로그 — 목록(전체 공개) + 수동 등록·자동 동기화(ADMIN 전용)
import { useMemo, useState } from 'react'
import type { ModelPrice, ModelPriceCreateRequest } from '../api/types'
import {
  useModelPrices,
  useCreateModelPrice,
  useSyncModelPrices,
} from '../hooks/useModelPrices'
import { useAuth } from '../auth/useAuth'
import { EmptyState, ErrorState } from './EmptyState'
import { SkeletonCard } from './Skeleton'

// 같은 provider+model 은 가장 최근 effectiveFrom 행만 노출한다.
// (자동 동기화가 가격이 바뀔 때마다 이력 행을 쌓으므로 현재가 1건만 보여준다)
function latestPerModel(prices: ModelPrice[]): ModelPrice[] {
  const byKey = new Map<string, ModelPrice>()
  for (const p of prices) {
    const key = `${p.provider}/${p.model}`
    const cur = byKey.get(key)
    if (!cur || p.effectiveFrom > cur.effectiveFrom) byKey.set(key, p)
  }
  return [...byKey.values()].sort((a, b) =>
    a.provider === b.provider
      ? a.model.localeCompare(b.model)
      : a.provider.localeCompare(b.provider),
  )
}

function fmtPer1k(v: number): string {
  // 1K 토큰당 USD — 작은 값도 보이도록 유효 자릿수 확보
  return `$${v.toFixed(v < 0.001 ? 6 : 4)}`
}

const inputStyle: React.CSSProperties = {
  backgroundColor: 'var(--color-surface)',
  border: '1px solid var(--color-border)',
  color: 'var(--color-text-primary)',
  borderRadius: '0.5rem',
  padding: '0.5rem 0.75rem',
  fontSize: '0.875rem',
  width: '100%',
  outline: 'none',
}

const labelStyle: React.CSSProperties = {
  fontSize: '0.75rem',
  fontWeight: 500,
  color: 'var(--color-text-secondary)',
  display: 'block',
  marginBottom: '0.375rem',
}

const DEFAULT_FORM = {
  provider: 'openai',
  model: '',
  inputPricePer1k: 0.0025,
  outputPricePer1k: 0.01,
}

function CreatePriceForm({ onClose }: { onClose: () => void }) {
  const [form, setForm] = useState(DEFAULT_FORM)
  const { mutate, isPending, error } = useCreateModelPrice()

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const payload: ModelPriceCreateRequest = {
      provider: form.provider.trim(),
      model: form.model.trim(),
      inputPricePer1k: form.inputPricePer1k,
      outputPricePer1k: form.outputPricePer1k,
      currency: 'USD',
      effectiveFrom: new Date().toISOString(),
    }
    mutate(payload, { onSuccess: onClose })
  }

  return (
    <form
      onSubmit={handleSubmit}
      className="rounded-xl p-5 flex flex-col gap-4 mb-4"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-accent)',
        boxShadow: 'var(--shadow-card)',
      }}
    >
      <h3 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
        단가 직접 등록 (커스텀/사내 모델)
      </h3>

      {error && <ErrorState message={(error as Error).message} />}

      <div className="grid grid-cols-2 gap-3">
        <div>
          <label htmlFor="mp-provider" style={labelStyle}>Provider</label>
          <input
            id="mp-provider"
            type="text"
            value={form.provider}
            onChange={(e) => setForm({ ...form, provider: e.target.value })}
            placeholder="openai"
            required
            style={inputStyle}
          />
        </div>
        <div>
          <label htmlFor="mp-model" style={labelStyle}>Model</label>
          <input
            id="mp-model"
            type="text"
            value={form.model}
            onChange={(e) => setForm({ ...form, model: e.target.value })}
            placeholder="gpt-4o"
            required
            style={inputStyle}
          />
        </div>
        <div>
          <label htmlFor="mp-input" style={labelStyle}>입력 단가 (1K 토큰당 USD)</label>
          <input
            id="mp-input"
            type="number"
            min={0}
            step="any"
            value={form.inputPricePer1k}
            onChange={(e) => setForm({ ...form, inputPricePer1k: parseFloat(e.target.value) || 0 })}
            required
            style={inputStyle}
          />
        </div>
        <div>
          <label htmlFor="mp-output" style={labelStyle}>출력 단가 (1K 토큰당 USD)</label>
          <input
            id="mp-output"
            type="number"
            min={0}
            step="any"
            value={form.outputPricePer1k}
            onChange={(e) => setForm({ ...form, outputPricePer1k: parseFloat(e.target.value) || 0 })}
            required
            style={inputStyle}
          />
        </div>
      </div>

      <div className="flex gap-2 justify-end">
        <button
          type="button"
          onClick={onClose}
          className="text-sm px-4 py-2 rounded-lg"
          style={{
            color: 'var(--color-text-secondary)',
            border: '1px solid var(--color-border)',
            backgroundColor: 'transparent',
            cursor: 'pointer',
          }}
        >
          취소
        </button>
        <button
          type="submit"
          disabled={isPending}
          className="text-sm px-4 py-2 rounded-lg font-medium transition-opacity"
          style={{
            backgroundColor: 'var(--color-accent)',
            color: 'white',
            border: 'none',
            cursor: isPending ? 'not-allowed' : 'pointer',
            opacity: isPending ? 0.7 : 1,
          }}
        >
          {isPending ? '저장 중…' : '저장'}
        </button>
      </div>
    </form>
  )
}

export function ModelPriceSection() {
  const { isAdmin } = useAuth()
  const { data: prices, isLoading, error } = useModelPrices()
  const sync = useSyncModelPrices()
  const [showForm, setShowForm] = useState(false)

  const rows = useMemo(() => latestPerModel(prices ?? []), [prices])

  return (
    <section aria-label="모델 단가">
      <div className="flex items-center justify-between mb-4 gap-2 flex-wrap">
        <div>
          <h2 className="text-base font-semibold" style={{ color: 'var(--color-text-primary)' }}>
            모델 단가
          </h2>
          <p className="text-xs mt-0.5" style={{ color: 'var(--color-text-secondary)' }}>
            비용 산정 기준 단가 카탈로그 · 1,000 토큰당 USD
          </p>
        </div>

        {isAdmin ? (
          <div className="flex items-center gap-2">
            <button
              onClick={() => sync.mutate()}
              disabled={sync.isPending}
              aria-label="LiteLLM 카탈로그에서 최신 단가 동기화"
              className="text-xs px-3 py-1.5 rounded-lg font-medium transition-opacity hover:opacity-80"
              style={{
                backgroundColor: 'var(--color-surface-raised)',
                color: 'var(--color-accent)',
                border: '1px solid var(--color-accent)',
                cursor: sync.isPending ? 'not-allowed' : 'pointer',
              }}
            >
              {sync.isPending ? '동기화 중…' : '🔄 LiteLLM 동기화'}
            </button>
            {!showForm && (
              <button
                onClick={() => setShowForm(true)}
                className="text-xs px-3 py-1.5 rounded-lg font-medium transition-opacity hover:opacity-80"
                style={{
                  backgroundColor: 'var(--color-accent)',
                  color: 'white',
                  border: 'none',
                  cursor: 'pointer',
                }}
              >
                + 단가 추가
              </button>
            )}
          </div>
        ) : (
          <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            관리자만 편집 가능
          </span>
        )}
      </div>

      {/* 동기화 결과/오류 피드백 */}
      {sync.isSuccess && sync.data && (
        <p className="text-xs mb-3" style={{ color: 'var(--color-text-secondary)' }}>
          동기화 완료 — 신규 {sync.data.inserted}건 · 변경없음 {sync.data.unchanged}건 (검사 {sync.data.scanned}건)
        </p>
      )}
      {sync.isError && (
        <div className="mb-3">
          <ErrorState message={`동기화 실패: ${(sync.error as Error).message}`} />
        </div>
      )}

      {isAdmin && showForm && <CreatePriceForm onClose={() => setShowForm(false)} />}

      {isLoading ? (
        <div className="grid gap-3">
          <SkeletonCard />
          <SkeletonCard />
        </div>
      ) : error ? (
        <ErrorState message="단가를 불러오지 못했습니다." />
      ) : rows.length === 0 ? (
        <EmptyState
          title="단가 없음"
          description={isAdmin ? '🔄 동기화 또는 + 단가 추가로 채우세요.' : '등록된 단가가 없습니다.'}
        />
      ) : (
        <div
          className="rounded-xl overflow-hidden"
          style={{ border: '1px solid var(--color-border)', maxHeight: '24rem', overflowY: 'auto' }}
        >
          <table className="w-full text-sm" style={{ borderCollapse: 'collapse' }}>
            <thead>
              <tr style={{ backgroundColor: 'var(--color-surface-raised)' }}>
                <th scope="col" className="text-left px-4 py-2 text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                  Provider
                </th>
                <th scope="col" className="text-left px-4 py-2 text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                  Model
                </th>
                <th scope="col" className="text-right px-4 py-2 text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                  입력 /1K
                </th>
                <th scope="col" className="text-right px-4 py-2 text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                  출력 /1K
                </th>
              </tr>
            </thead>
            <tbody>
              {rows.map((p) => (
                <tr key={`${p.provider}/${p.model}`} style={{ borderTop: '1px solid var(--color-border)' }}>
                  <td className="px-4 py-2" style={{ color: 'var(--color-text-secondary)' }}>
                    {p.provider}
                  </td>
                  <td className="px-4 py-2 font-medium" style={{ color: 'var(--color-text-primary)' }}>
                    {p.model}
                  </td>
                  <td className="px-4 py-2 text-right tabular-nums" style={{ color: 'var(--color-text-primary)' }}>
                    {fmtPer1k(p.inputPricePer1k)}
                  </td>
                  <td className="px-4 py-2 text-right tabular-nums" style={{ color: 'var(--color-text-primary)' }}>
                    {fmtPer1k(p.outputPricePer1k)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
