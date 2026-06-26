# TokenLedger — PRD

> LLM API 사용량·비용 추적 + 예산 알림 대시보드
> 백엔드: Java 21 / Spring Boot · 프론트: React

| 항목 | 값 |
|---|---|
| 제품명 | TokenLedger |
| 문서 버전 | v0.1 (초안) |
| 작성일 | 2026-06-24 |
| 상태 | 설계 확정 전 (PRD 리뷰 단계) |

---

## 1. 배경 & 문제 정의

2026년 거의 모든 팀이 LLM API(OpenAI, Anthropic, Google 등)를 제품에 쓰지만, **비용 가시성**은 여전히 취약하다.

- 프로바이더 콘솔은 **계정 단위 합계**만 보여줘 *어느 프로젝트/기능/모델*이 비용을 유발했는지 귀속이 어렵다.
- 비용 초과를 **월말 청구서**에서야 사후 인지한다 — 선제적 예산 통제가 없다.
- 토큰 사용량과 비용을 **하나의 사실 원장(ledger)** 으로 모으는 표준 내부 도구가 없다.

**TokenLedger**는 각 LLM 호출을 사용량 이벤트로 수집해, 프로젝트·모델별로 비용을 귀속하고, 예산 임계를 넘으면 **정확히 한 번** 알린다.

> 메타 포인트: 이 프로젝트 자체를 AI 도구(Claude Code)로 개발하며, 그 과정에서 발생하는 토큰/비용을 추적하는 도구를 만든다. 도그푸딩이 곧 데모 데이터가 된다.

---

## 2. 목표 / 비목표

### Goals
- G1. LLM 호출을 **사용량 이벤트**로 수집하고 멱등하게 저장한다(중복 비용 집계 방지).
- G2. 토큰 수를 **가격 카탈로그**로 환산해 **서버측에서 비용을 산정**한다.
- G3. 기간·프로젝트·모델 **차원별로 사용량/비용을 집계 조회**한다.
- G4. 예산을 설정하고, 누적 지출이 임계를 넘으면 **정확히 1회** 알림을 생성한다.
- G5. 위 API를 활용하는 **React 대시보드**(추세 차트·예산 게이지·알림)를 제공한다.
- G6. **로컬에서 한 번에 실행·테스트** 가능해야 한다.

### Non-goals (이번 범위 밖 — §10 로드맵으로 이연)
- 실제 결제/청구(billing), 인보이스 발행.
- LLM 호출 **프록시/게이트웨이** 기능(우리는 *기록*만, 호출 중개 안 함).
- 풀 멀티테넌시(조직/워크스페이스 격리) — 프로젝트는 *차원(tag)* 으로만 다룬다.
- 실시간 스트리밍 집계, 대용량 파티셔닝/샤딩.
- 외부 알림 발송(Slack/Email) — MVP는 **인앱 알림 레코드**까지.

---

## 3. 페르소나 & 핵심 유스케이스

| 페르소나 | 역할 | 권한 |
|---|---|---|
| 플랫폼 엔지니어 | 예산 설정, 알림 모니터링, 가격 카탈로그 관리 | `ADMIN` |
| 팀 리드 | 프로젝트별 비용 조회 | `VIEWER` |
| 수집 클라이언트 | 각 LLM 호출 후 사용량 이벤트 전송 | API 키(서비스 계정) |

**유스케이스**
- UC1. 클라이언트가 LLM 호출 직후 `POST /usage-events`로 사용량을 보고한다.
- UC2. 리드가 대시보드에서 "이번 달 프로젝트 A의 모델별 비용 추세"를 본다.
- UC3. 엔지니어가 프로젝트 A에 월 $500 예산을 설정한다.
- UC4. 누적 지출이 80%/100%를 넘으면 알림이 생성되고 대시보드에 뜬다.

---

## 4. 핵심 기능 (우선순위)

| ID | 기능 | 우선순위 |
|---|---|---|
| F1 | 사용량 이벤트 수집(멱등) | MVP |
| F2 | 가격 카탈로그 기반 서버측 비용 산정 | MVP |
| F3 | 사용량/비용 집계 조회(기간·그룹) | MVP |
| F4 | 예산 CRUD | MVP |
| F5 | 예산 초과 평가 & 정확히-1회 알림 | MVP (차별점) |
| F6 | React 대시보드 | MVP |
| F7 | 인증/인가(JWT, ADMIN/VIEWER) | 확장 |
| F8 | 자동 API 문서(OpenAPI/Swagger UI) | 확장 |
| F9 | 동시성·정합성 테스트(Testcontainers) | 확장 |
| F10 | 일별 비용 롤업 테이블(집계 가속) | ✅ 구현 완료 |
| F11 | 키/유저 비용 귀속 (`groupBy=apiKey`·`user`) | ✅ 구현 완료 |
| F12 | 예산 소진율 예측 (`GET /budgets/forecast`) | ✅ 구현 완료 |
| F13 | 이상 비용 탐지 (`GET /usage/anomalies`) | ✅ 구현 완료 |

---

## 5. 기능 상세 (동작 규칙)

### F1. 사용량 이벤트 수집 — `POST /usage-events`
- 입력: `eventId`(클라이언트 생성 멱등키, 필수), `provider`, `model`, `inputTokens`, `outputTokens`, `projectTag`, `occurredAt`(ISO-8601, UTC 권장), `costOverride?`.
- **멱등성**: `eventId` 유니크. 같은 `eventId` 재전송 시 새로 저장하지 않고 기존 리소스를 반환(`200`) — *재시도가 비용을 이중 집계하지 않는다.*
- 검증: 토큰 ≥ 0, `occurredAt` 미래 거부, `model` 필수. 실패 시 `400` + 필드 오류.

### F2. 서버측 비용 산정
- `ModelPrice(provider, model, inputPricePer1K, outputPricePer1K, currency='USD', effectiveFrom)`.
- 비용 = `inputTokens/1000 * inputPricePer1K + outputTokens/1000 * outputPricePer1K`, **`DECIMAL(18,6)`** (부동소수점 금지).
- `occurredAt` 시점에 유효한 최신 가격(effectiveFrom ≤ occurredAt) 적용.
- 가격 미등록 모델: 거부하지 않고 `unpriced=true`로 저장(비용 null) + 대시보드에 "미가격" 노출. `costOverride` 제공 시 그 값을 신뢰.

### F2-a. 단가 자동 동기화 (구현 완료)
모델 단가는 LiteLLM 카탈로그에서 자동으로 동기화된다. 수동 등록 없이도 최신 단가가 유지된다.

**갱신 트리거 3가지:**
1. **Flyway V3 시드** — 최초 마이그레이션 시 openai/anthropic 주요 10개 모델 초기 단가 적재.
2. **매일 06:00 KST 자동 스케줄** — `@Scheduled` cron(`Asia/Seoul` 기준). 기본 ON. 실패 시 로그만 남기고 다음 주기에 재시도.
3. **수동** — `POST /model-prices/sync` (ADMIN 전용, 프론트 🔄 버튼). 응답: `SyncResult { scanned, inserted, unchanged, skipped, syncedAt }`.

`GET /model-prices`는 인증된 사용자(VIEWER 이상)가 모델별 최신가를 조회할 수 있다.

### F3. 집계 조회 — `GET /usage`
- 쿼리: `from`, `to`(필수), `groupBy`(기본 `day`), `project?`, `model?`, `tz=Asia/Seoul`(기본).
- **다차원 그룹**: `groupBy`는 시간 버킷(`day`·`week`·`month`, 상호 배타적)과 비-시간 차원(`model`·`project`·`user`·`apiKey`)의 **쉼표 구분 순서 조합**을 받는다(예: `day,model`, `week,user`, `month,project`, `user,apiKey`). 시간 버킷 두 개 이상 지정 시 `400`. 운영 드릴다운(일/주/월별×모델·유저, 프로젝트별, 유저→키 계층)을 단일 엔드포인트로 지원.
- 응답: 그룹별 `totalCost`, `inputTokens`, `outputTokens`, `eventCount`, `unpricedCount` + 선택 차원만 채운 `date`/`model`/`project`(그 외 `null`), 합성 `key`.
- `occurredAt`는 UTC 저장, 일자 그룹은 `tz` 기준으로 버킷팅. `project`는 태그 없으면 `(untagged)` 라벨이며, `project=(untagged)` 필터는 `project_tag IS NULL` 로 해석되어 태그 없는 사용량도 드릴다운할 수 있다.
- **검증**: 미허용·중복·빈 차원은 `400`. `groupBy`는 열거형으로만 매핑(원문자열 SQL 미주입), 값은 바인딩 파라미터.

### F4. 예산 — `/budgets`
- `Budget(scope=GLOBAL|PROJECT, projectTag?, period ∈ {DAILY, WEEKLY, MONTHLY, YEARLY}, limitAmount, currency='USD', active)`.
- CRUD. 동일 `(scope, projectTag, period)` 활성 예산은 1개로 제약(부분 유니크 인덱스 보장 → 중복 시 409).
- 기간 경계(`periodStart`/`periodEnd`/`periodLengthDays`)는 `BudgetPeriod` 열거형이 단일 진실 원천으로 계산. 누적·예측·알림 모두 기간 인식.

### F5. 예산 초과 평가 & 정확히-1회 알림 (★ 차별점)
- 사용량 이벤트가 저장될 때, 해당 기간(월)의 **누적 지출을 원자적으로 갱신**한다.
- 누적이 임계 도달 시 알림 생성: `WARN`(≥80%), `CRITICAL`(≥100%).
- **정확히-1회 보장**: `Alert`에 `UNIQUE(budget_id, period_start, level)`. 동시 이벤트 다수가 동시에 임계를 넘겨도 알림은 레벨당 1건만 생성된다(중복 키 충돌은 무시).
- §9의 동시성 테스트로 증명한다.

### F6. React 대시보드
- **FilterBar**: 날짜 범위 프리셋(최근 7일 / 30일 / 90일 / 이번 달 / 지난 달) + 수동 날짜 입력.
- **GranularityToggle** (`src/lib/granularity.ts`): 일/주/월 집계 단위 토글 — 세 개의 시계열 차트를 동시에 구동.
- **DailyModelStackedChart**: `groupBy=<bucket>,model` 기반 시간×모델 스택 차트.
- **DailyUserStackedChart**: `groupBy=<bucket>,user` 기반 시간×유저 스택 차트.
- **UserKeyBreakdownSection**: `groupBy=user,apiKey` 단일 쿼리로 유저→API 키 계층 드릴다운.
- **ProjectBreakdownSection**: 프로젝트별 비용 바 리스트 + 클릭 시 일별×모델 및 유저별 드릴다운.
- **BudgetSection**: 예산 생성 폼(scope / projectTag / 기간 드롭다운: 일/주/월/연, `src/lib/budget.ts`) + 예산 목록.
- **BudgetForecastSection**: 예산별 소진율 예측 카드(기간 배지(일/주/월/연), 상태 배지, 예상 초과일) + GLOBAL 월별 예산 기준 ComposedChart.

### F7. 인증/인가
- `POST /auth/login` → JWT(무상태). 역할 `ADMIN`/`VIEWER`.
- `ADMIN`: 예산/가격 쓰기. `VIEWER`: 조회. 수집 엔드포인트는 서비스 API 키(헤더)로 분리.

### F11. 키/유저 비용 귀속 (구현 완료)
- 수집 시 `ApiKeyAuthenticationFilter`가 인증된 API 키 id를 `UsageEvent.apiKeyId`로 저장 (Flyway V4 `ALTER TABLE`).
- `GET /usage`의 `groupBy`에 `apiKey`·`user` 차원 추가: `apiKey`는 `usage_event.api_key_id` 직접 집계, `user`는 `LEFT JOIN api_key`로 `user_id` 파생.
- 대시보드: `UserKeyBreakdownSection` — `groupBy=user,apiKey` 단일 쿼리로 유저→API 키 계층 드릴다운(유저 행 클릭 시 하위 키 목록 펼침).

### F10 / F13. 일별 롤업 + 이상 비용 탐지 (구현 완료)
- **롤업** (`usage_daily_rollup`, Flyway V5): `UsageRollupService.recomputeAll()` — UTC 일자 버킷으로 `DELETE + INSERT … SELECT GROUP BY date, project_tag, model, api_key_id`. 멱등. 수집 경로와 디커플링되어 자정 스케줄 + 기동 시 실행.
- **이상 탐지** (`cost_anomaly`, Flyway V6): trailing-window z-score `(observed − mean) / stddev` (window=14, minPrior=3, threshold=3.0). GLOBAL/PROJECT/MODEL 3개 스코프. 롤업 후 순서대로 실행(멱등 UPSERT). 엔드포인트 `GET /usage/anomalies` (VIEWER↑), `POST /usage/anomalies/detect` (ADMIN).
- 데모 이상치 2건: MODEL 스코프 `gpt-4o-mini` 2026-06-21 주입 스파이크(z≈23.67), PROJECT 스코프 `project-beta` 2026-06-18 기존 스파이크(z≈4.44).

### F12. 예산 소진율 예측 (구현 완료)
- 마이그레이션 없음 — 기존 `budget`·`budget_usage` 읽기 전용.
- `BudgetForecastCalculator` (순수 함수): `elapsedFraction = (now − periodStart) / (periodEnd − periodStart)`, `projectedTotal = accumulated / elapsedFraction`, `status ∈ {ON_TRACK, AT_RISK, OVER_BUDGET}` (임계 0.80/1.00).
- 엔드포인트 `GET /budgets/forecast` (VIEWER↑). 기존 `alert`(사후 반응)와 달리 기간 내 초과를 **선제적**으로 경보한다.
- 데모: GLOBAL 예산 $500, 누적 $488.505, 예상 총비용 ≈$604.85 → **OVER_BUDGET**.
- 대시보드: `BudgetForecastSection` — 예산별 카드(상태 배지, 예상 초과일) + 전역 ComposedChart.

---

## 6. 비기능 요구사항 (NFR)

- **정합성**: 멱등 수집(F1), 정확히-1회 알림(F5). 비용은 DECIMAL.
- **동시성**: 누적 갱신은 DB 원자적 연산(UPSERT/`UPDATE ... RETURNING`)으로 경쟁 안전.
- **보안**: JWT, 입력 검증, 비밀값은 환경변수, SQL 파라미터 바인딩, 에러 메시지에 내부정보 비노출.
- **성능**: 집계 쿼리는 인덱스 기반, 목록은 페이지네이션. 설계 문서에 `EXPLAIN ANALYZE` 근거 첨부.
- **로컬 실행(Docker 우선)**: `docker compose up` **한 번**으로 Postgres + 백엔드 + 프론트가 모두 기동되어 누구나 별도 설치 없이 재현 가능해야 한다. (개발용 핫리로드 모드는 보조 경로로 제공)
- **관측성**: 구조화 로깅, 수집 거부/미가격 카운트 로깅.
- **시간대**: 저장은 `timestamptz`(UTC), 표시/집계는 파라미터 TZ.

---

## 7. 데이터 모델 개요

> ERD·인덱스 설계·금액 정밀도 정본은 **DESIGN.md §4 (DB 설계)**. 아래는 제품 관점 요약.

```
AppUser(id, email, passwordHash, role)                         -- 인증
ApiKey(id, userId FK, keyHash, active)                         -- 수집 클라이언트
UsageEvent(id, eventId⭐uniq, provider, model, inputTokens,
           outputTokens, cost DECIMAL, unpriced, projectTag,
           apiKeyId FK nullable,                               -- V4: 귀속
           occurredAt timestamptz, createdAt)
ModelPrice(id, provider, model, inputPricePer1K, outputPricePer1K,
           currency, effectiveFrom)  -- uniq(provider,model,effectiveFrom)
Budget(id, scope, projectTag?, period, limitAmount, currency, active)
BudgetUsage(budgetId, periodStart, accumulatedCost)  -- 누적(원자적 갱신)
Alert(id, budgetId, periodStart, level, firedAt)     -- uniq(budgetId,periodStart,level)
UsageDailyRollup(id, usageDate, projectTag?, model?, apiKeyId?,  -- V5: 롤업
                 totalCost, totalInput, totalOutput, eventCount)
                 -- uniq NULLS NOT DISTINCT (usageDate, projectTag, model, apiKeyId)
CostAnomaly(id, usageDate, scope, scopeKey?, observed, baseline,  -- V6: 이상 탐지
            zScore, detectedAt)
            -- uniq NULLS NOT DISTINCT (usageDate, scope, scopeKey)
```

**핵심 인덱스(근거는 DESIGN.md §4.4)**
- `UsageEvent`: `UNIQUE(eventId)`(멱등), 복합 `(projectTag, occurredAt)`·`(model, occurredAt)`(차원별 시계열 집계), `(apiKeyId, occurredAt)`(귀속 집계).
- `ModelPrice`: `UNIQUE(provider, model, effectiveFrom)`(시점 가격 조회).
- `Alert`: `UNIQUE(budgetId, periodStart, level)`(정확히-1회).
- `UsageDailyRollup`: `UNIQUE NULLS NOT DISTINCT (usageDate, projectTag, model, apiKeyId)`(멱등 재계산).
- `CostAnomaly`: `UNIQUE NULLS NOT DISTINCT (usageDate, scope, scopeKey)`(탐지 멱등성).

---

## 8. API 개요

> 엔드포인트 목록·요청/응답 예시·상태코드 정본은 **DESIGN.md §5 (API 설계)**. 아래는 제품 관점 요약.

| Method | Path | 설명 | 주요 상태코드 |
|---|---|---|---|
| POST | `/usage-events` | 사용량 수집(멱등) | 201 / 200(중복) / 400 |
| GET | `/usage` | 집계 조회(기간·그룹) | 200 / 400 |
| GET | `/usage-events` | 이벤트 목록(페이지) | 200 |
| POST | `/model-prices` | 가격 등록(ADMIN) | 201 / 409 |
| PUT | `/model-prices/{provider}/{model}` | 현재 단가 설정/교체(ADMIN, 멱등) | 200 |
| POST | `/model-prices/sync` | 단가 자동 동기화(ADMIN) | 200 |
| GET | `/model-prices` | 가격 목록(모델별 최신가) | 200 |
| POST | `/budgets` | 예산 생성(ADMIN) | 201 / 409 |
| GET | `/budgets` | 예산 목록 | 200 |
| PATCH | `/budgets/{id}` | 예산 수정(ADMIN) | 200 / 404 |
| DELETE | `/budgets/{id}` | 예산 비활성(ADMIN) | 204 / 404 |
| GET | `/alerts` | 알림 목록 | 200 |
| GET | `/budgets/forecast` | 예산 소진율 예측 | 200 |
| GET | `/usage/anomalies` | 이상 비용 목록 | 200 |
| POST | `/usage/anomalies/detect` | 이상 탐지 수동 실행(ADMIN) | 200 |
| POST | `/auth/login` | 로그인(JWT) | 200 / 401 |

요청/응답 예시는 설계 문서 §API 설계에서 1개 이상 첨부.

---

## 9. 동시성·정합성 시나리오 (★ 검증 대상)

| 시나리오 | 보장 | 검증 |
|---|---|---|
| 같은 `eventId` 재전송 N회 | 1건만 저장, 비용 1회 집계 | 통합테스트 |
| 동시 이벤트가 동시에 예산 임계 초과 | 레벨당 알림 정확히 1건 | 멀티스레드 테스트(ExecutorService + CountDownLatch) |
| 누적 지출 동시 갱신 | 합계 유실/이중계산 없음 | 동시성 테스트 + DB 원자연산 |

---

## 10. 완료 정의(DoD) & 범위 밖/로드맵

**DoD**
- [ ] `docker compose up` 후 백엔드/프론트 로컬 기동, README대로 재현.
- [ ] F1~F6 동작, F5 정확히-1회 알림 테스트 통과.
- [ ] 설계 문서 7항목 완성(ERD·구성도·요청흐름·API예시·인덱스 근거·AI활용·한계).
- [ ] 핵심 경로 단위/통합 테스트 + 1개 동시성 테스트.

**향후(시간이 더 있다면)** — 설계문서 §7용

- 외부 알림(Slack/Email).
- 멀티 통화/환율 지원.
- 풀 멀티테넌시, 비동기 대용량 수집(큐).
- 원시 이벤트 보존정책/파티셔닝.
- `apiKey`/`user` 필터 추가로 귀속 드릴다운 완성.
- 이상 탐지 고도화(ML 기반 계절성 모델).
- 토큰 종류 세분화 과금(캐시·추론 토큰 필드/단가 티어 확장).

---

## 11. AI 도구 활용 계획 (설계문서 §6 대비)

- Claude Code로 PRD/PLAN/스캐폴드/테스트 생성, Context7로 Spring Boot 3.5.x·라이브러리 최신 API 검증.
- AI 생성 코드 중 **직접 수정한 부분과 이유**는 **DESIGN.md §6 (AI 도구 활용 내역)** 에 기록(비용 산정 정밀도, 동시성 원자연산, 시간대 처리 등 판단이 필요한 지점).

---

## 12. 리스크 & 완화

| 리스크 | 완화 |
| --- | --- |
| 스코프 과대 | MVP(F1~F6) / 확장(F7~F9) 분리, 확장 기능은 컷 가능 |
| 가격 미등록 모델 | `unpriced` 플래그로 저장(거부X) |
| 시간대 집계 혼동 | UTC 저장 + TZ 파라미터 명시 |
| 동시 누적 경쟁 | DB 원자적 UPSERT, 유니크 제약 |
| 최신 SB 4.0 미성숙 | 생태계 성숙한 3.5.x 선택(근거 문서화) |
