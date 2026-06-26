# TokenLedger — 설계 문서 (DESIGN)

> LLM API 사용량·비용 추적 + 예산 알림 대시보드
> 백엔드: Java 21 / Spring Boot 3.5.3 · 프론트: React 19 · DB: PostgreSQL 16

본 문서는 제출 요건의 **설계 문서 7항목**을 한 파일에 담는다. 선행 문서로 [PRD.md](./PRD.md)(제품 요구사항)와 [PLAN.md](./PLAN.md)(구현 계획)가 있으며, 본 문서는 그 내용을 **실제 구현된 코드 기준으로 확정·정리**한 것이다.

| 항목 | 값 |
|---|---|
| 제품명 | TokenLedger |
| 저장소 구성 | 모노레포 (`backend/` Spring Boot · `frontend/` React · `docs/` 설계 문서) |
| 실행 | `docker compose up --build` → 프론트 :3000 · API :8080 · Swagger `/swagger-ui` |

---

## 1. 서비스 개요

### 무엇을 만들었는가
**TokenLedger**는 각 LLM API 호출을 *사용량 이벤트*로 수집하여 **프로젝트·모델별로 비용을 귀속**하고, 예산 임계를 넘으면 **정확히 한 번** 알림을 발생시키는 내부 비용 관측 도구다.

### 왜 이 주제인가 (문제 정의)
2026년 거의 모든 팀이 LLM API를 제품에 쓰지만 **비용 가시성**은 취약하다.
- 프로바이더 콘솔은 **계정 단위 합계**만 보여줘 *어느 프로젝트/기능/모델*이 비용을 유발했는지 귀속이 어렵다.
- 비용 초과를 **월말 청구서**에서야 사후 인지한다 — 선제적 통제가 없다.
- 토큰 사용량과 비용을 **하나의 사실 원장(ledger)** 으로 모으는 표준 도구가 없다.

### 서비스의 두 축
| 축 | 의미 | 책임 |
|---|---|---|
| ① **모은다** | LLM 호출을 수집하고 **서버측에서 비용을 산정**해 저장 | `usage` + `pricing` |
| ② **통제한다** | 수집 시점에 **예산 대비 누적을 평가**하고 임계 초과 시 알림 | `budget` + `alert` |

> 메타 포인트: 이 프로젝트 자체를 AI 도구(Claude Code)로 개발하며, 그 과정에서 발생하는 토큰/비용을 추적하는 도구를 만든다 — 도그푸딩이 곧 데모 데이터가 된다.

### 핵심 가치 (차별점)
1. **멱등 수집** — `event_id` 유니크 키로 재시도가 비용을 이중 계상하지 않음
2. **서버측 비용 산정** — 가격 카탈로그 기반, `DECIMAL(18,6)` 정밀 연산 (부동소수점 금지)
3. **원자적 누적** — `INSERT … ON CONFLICT … RETURNING` 단일 SQL로 lost-update 방지
4. **정확히-1회 알림** — `UNIQUE` 제약 + `ON CONFLICT DO NOTHING`으로 동시성에도 레벨당 1건 보장

---

## 2. 기술 스택 선택 근거

| 영역 | 선택 | 대안 | 선택 이유 |
|---|---|---|---|
| 언어/런타임 | **Java 21 (LTS)** | Java 17 | 최소 버전(≥17) 충족 + 최신 LTS. record/sealed/pattern matching 활용 |
| 프레임워크 | **Spring Boot 3.5.3** | Spring Boot 4.0(GA), Quarkus | 4.0은 출시됐으나 springdoc·jjwt·Testcontainers 생태계 성숙도 고려해 3.5.x — *최신을 알지만 안정성으로 판단* |
| 빌드 | **Gradle (Kotlin DSL)** | Maven | 증분 빌드, 간결한 타입 안전 DSL |
| **DB** | **PostgreSQL 16** | H2, MySQL | **본 서비스의 핵심 의존성.** 부분 유니크 인덱스(활성 예산 1개 제약), `ON CONFLICT … RETURNING`(원자적 누적), `date_trunc(… AT TIME ZONE)`(시간대 집계), `DECIMAL`/`timestamptz`. H2로는 동시성·인덱스 설계를 제대로 증명하기 어렵다 |
| 마이그레이션 | **Flyway** | Liquibase, ddl-auto | 버전드 SQL = 재현성. `ddl-auto=validate`로 스키마 드리프트 차단 |
| 영속성 | **Spring Data JPA(Hibernate)** + 집계/누적은 네이티브·JdbcTemplate | jOOQ, MyBatis | 표준·생산성. 단 **집계와 원자적 누적은 네이티브 SQL**로 인덱스·`ON CONFLICT` 활용 |
| 인증 | **Spring Security + JWT(jjwt)** | 세션, OAuth2 | 무상태·테스트 용이. 서비스 범위에 적정 |
| API 문서 | **springdoc-openapi (Swagger UI)** | 수기 문서 | 자동화 + API 탐색 편의. Authorize 이중 스킴(JWT·X-Api-Key)·`@Tag` 그룹화·표준 에러 응답 문서화(§3.4) |
| 테스트 | **JUnit 5 + Testcontainers(Postgres) + AssertJ** | H2 모킹 | 운영 DB와 **동일 엔진**에서 검증 — 특히 동시성 테스트 신뢰성 |
| 프론트 | **React 19 + Vite + TypeScript** | CRA, Next.js | 가볍고 빠름. SPA 대시보드엔 Next는 과함 |
| 서버 상태 | **TanStack Query v5** | Redux | 캐싱/SWR·로딩·에러 상태 표준화 |
| 차트 | **Recharts** | visx, Chart.js | 선언적, 대시보드 빠른 구축 |
| 스타일 | **Tailwind CSS** | MUI | 템플릿틱 회피·경량, 디자인 토큰으로 의도적 위계 |
| 컨테이너 | **Docker + docker compose** | 로컬 직접 설치 | 한 번에 로컬 재현 |

---

## 3. 시스템 구성도

### 3.1 컴포넌트 관계

```mermaid
flowchart LR
  client["수집 클라이언트<br/>(서버 간 통신)"] -- "POST /usage-events<br/>X-Api-Key" --> be
  browser["React 대시보드<br/>(사람)"] -- "GET /usage·/budgets·/alerts<br/>Authorization: Bearer JWT" --> be

  subgraph be["Spring Boot (8080)"]
    sec["Security 필터 체인<br/>ApiKeyFilter → JwtFilter"]
    ctrl[Controller] --> svc[Service]
    svc --> price["비용 산정<br/>CostCalculator + ModelPrice"]
    svc --> budget["예산 평가<br/>원자적 누적 + 정확히-1회 알림"]
    svc --> repo[("JPA / JdbcTemplate")]
    sec -.-> ctrl
  end

  repo --> db[("PostgreSQL 16<br/>Flyway 관리 스키마")]
```

### 3.2 요청 흐름 — 수집 (`POST /usage-events`)

```mermaid
sequenceDiagram
  participant C as 수집 클라이언트
  participant F as ApiKeyFilter
  participant S as UsageEventService
  participant P as CostCalculator
  participant B as BudgetAccumulationService
  participant DB as PostgreSQL

  C->>F: POST /usage-events (X-Api-Key)
  F->>F: SHA-256 해시 → api_key 조회 → ROLE_SERVICE
  F->>S: ingest(request)
  S->>S: occurredAt 미래면 400
  S->>DB: findByEventId (멱등 체크)
  alt 이미 존재 (중복)
    DB-->>S: 기존 행
    S-->>C: 200 OK (이중 계상 없음)
  else 신규
    S->>P: 비용 산정 (가격카탈로그 / DECIMAL)
    P-->>S: cost, unpriced
    S->>DB: INSERT usage_event (UNIQUE event_id)
    Note over S,DB: 동시 INSERT 충돌 시 catch → 기존 반환(200)
    alt 신규 & priced
      S->>B: accumulate(cost, projectTag, occurredAt)
      B->>DB: UPSERT budget_usage ON CONFLICT RETURNING (원자적)
      B->>DB: INSERT alert ON CONFLICT DO NOTHING (정확히-1회)
    end
    S-->>C: 201 Created
  end
```

### 3.3 인증 흐름
- **두 인증 필터**가 Security 체인에서 순서대로 동작한다(있으면 신분 부여, 없으면 통과).
  - `ApiKeyAuthenticationFilter` — `POST /usage-events`에만 적용, `X-Api-Key` → SHA-256 → `ROLE_SERVICE`
  - `JwtAuthenticationFilter` — `Authorization: Bearer` → HS256 검증 → `ROLE_ADMIN`/`ROLE_VIEWER`
- **차단은 `authorizeHttpRequests`가 담당**: 미인증 → 401 JSON, 권한 부족 → 403 JSON. 세션은 STATELESS, CSRF 비활성.

### 3.4 Swagger UI 문서화
- **Authorize 이중 스킴**: Swagger 우상단 **Authorize** 다이얼로그에 두 스킴이 노출된다 — 대시보드 엔드포인트용 `bearer-jwt`(HTTP bearer JWT, 전역 적용)와 수집 엔드포인트(`POST /usage-events`) 전용 `api-key`(`X-Api-Key` 헤더). `POST /auth/login`은 전역 요건을 비워(`@SecurityRequirements({})`) 공개로 표기된다.
- **표준 에러 응답**: 보호 핸들러는 `400`/`401`/`403`을 `ErrorResponse` 봉투(`GlobalExceptionHandler.ErrorResponse`)로 일괄 문서화(`@ApiErrorResponses`)하며, `POST /model-prices`·`POST /budgets`에는 `409`, `PATCH`/`DELETE /budgets/{id}`에는 `404`를 추가 명시한다.
- **그룹화**: 컨트롤러는 `@Tag`로 묶인다 — Auth · Usage Ingestion · Analytics · Anomaly Detection · Alerts · Model Prices · Budgets.

---

## 4. DB 설계

### 4.1 ERD

```mermaid
erDiagram
  app_user ||--o{ api_key : "발급"
  budget ||--o{ budget_usage : "기간별 누적"
  budget ||--o{ alert : "임계 알림"
  model_price ||..o{ usage_event : "비용 산정(논리적: provider+model)"
  api_key ||--o{ usage_event : "귀속(nullable)"
  usage_event ||--o{ usage_daily_rollup : "롤업 집계"
  usage_daily_rollup ||--o{ cost_anomaly : "이상 탐지 소스"

  app_user {
    bigint id PK
    varchar email UK
    varchar password_hash
    varchar role "ADMIN | VIEWER"
  }
  api_key {
    bigint id PK
    bigint user_id FK
    varchar key_hash UK "SHA-256, 원문 불보관"
    boolean active
  }
  model_price {
    bigint id PK
    varchar provider
    varchar model
    decimal input_price_per_1k "DECIMAL(18,6)"
    decimal output_price_per_1k "DECIMAL(18,6)"
    timestamptz effective_from
  }
  usage_event {
    bigint id PK
    varchar event_id UK "멱등 키"
    varchar provider
    varchar model
    bigint input_tokens
    bigint output_tokens
    decimal cost "DECIMAL(18,6)"
    boolean unpriced
    varchar project_tag "NULL 가능"
    bigint api_key_id FK "NULL 가능 — V4 귀속"
    timestamptz occurred_at
  }
  budget {
    bigint id PK
    varchar scope "GLOBAL | PROJECT"
    varchar project_tag
    varchar period "DAILY | WEEKLY | MONTHLY | YEARLY"
    decimal limit_amount "DECIMAL(18,6)"
    boolean active
  }
  budget_usage {
    bigint id PK
    bigint budget_id FK
    timestamptz period_start
    decimal accumulated_cost "DECIMAL(18,6)"
  }
  alert {
    bigint id PK
    bigint budget_id FK
    timestamptz period_start
    varchar level "WARN | CRITICAL"
    timestamptz fired_at
  }
  usage_daily_rollup {
    bigint id PK
    date usage_date
    varchar project_tag "NULL 가능"
    varchar model "NULL 가능"
    bigint api_key_id FK "NULL 가능"
    decimal total_cost "DECIMAL(18,6)"
    bigint total_input
    bigint total_output
    bigint event_count
  }
  cost_anomaly {
    bigint id PK
    date usage_date
    varchar scope "GLOBAL | PROJECT | MODEL"
    varchar scope_key "NULL 가능"
    decimal observed "DECIMAL(18,6)"
    decimal baseline "DECIMAL(18,6)"
    decimal z_score "DECIMAL(18,6)"
    timestamptz detected_at
  }
```

### 4.2 단가 자동 동기화 메커니즘

`model_price` 레코드는 세 가지 경로로 갱신된다.

| 트리거 | 방식 | 상세 |
|---|---|---|
| **V3 Flyway 시드** | 최초 마이그레이션 1회 | openai / anthropic 주요 10개 모델 초기 단가를 DB에 적재 |
| **매일 06:00 KST 자동 스케줄** | `@Scheduled` cron (`Asia/Seoul` 기준) | 기본 ON (`app.price-sync.scheduled-enabled=true`). 실패해도 예외를 삼키고 로그만 남기며 다음 주기에 재시도 |
| **수동 동기화** | `POST /model-prices/sync` (ADMIN 전용) | 프론트 🔄 버튼 또는 직접 API 호출. 응답: `SyncResult { scanned, inserted, unchanged, skipped, syncedAt }` |

**소스 및 필터**
- 소스 URL: `https://raw.githubusercontent.com/BerriAI/litellm/main/model_prices_and_context_window.json`
- 필터: `litellm_provider ∈ {openai, anthropic}` + `mode=chat`
- 단가 변환: LiteLLM의 토큰당 USD × 1000 → `input_price_per_1k` / `output_price_per_1k` (DECIMAL(18,6), **1,000토큰당 USD**)
- insert-if-changed 방식: 기존 단가와 동일하면 unchanged 처리, 변경 시에만 새 행 INSERT(이력 보존)

**설정 프로퍼티**

| 프로퍼티 | 환경변수 | 기본값 |
|---|---|---|
| `app.price-sync.source-url` | `PRICE_SYNC_SOURCE_URL` | LiteLLM 원본 URL |
| `app.price-sync.providers` | `PRICE_SYNC_PROVIDERS` | `openai,anthropic` |
| `app.price-sync.scheduled-enabled` | `PRICE_SYNC_SCHEDULED_ENABLED` | `true` |
| `app.price-sync.cron` | `PRICE_SYNC_CRON` | `0 0 6 * * *` (매일 06:00) |
| `app.price-sync.zone` | `PRICE_SYNC_ZONE` | `Asia/Seoul` |

### 4.3 마이그레이션 이력 (Flyway V1…V6)

| 버전 | 파일 | 내용 |
|---|---|---|
| V1 | `V1__baseline.sql` | 앱 부트스트랩 — `schema_version_log` 메타 테이블만 생성 (도메인 테이블은 V2에서 추가) |
| V2 | `V2__domain.sql` | 도메인 테이블 — `usage_event`, `model_price`, `budget`, `budget_usage`, `alert` + 전체 인덱스·제약 |
| V3 | `V3__seed_model_prices.sql` | openai / anthropic 주요 10개 모델 초기 단가 시드 |
| V4 | `V4__usage_attribution.sql` | `usage_event`에 `api_key_id BIGINT REFERENCES api_key(id)` 컬럼(nullable) 추가 + `idx_usage_event_api_key_occurred (api_key_id, occurred_at)` 인덱스 |
| V5 | `V5__usage_daily_rollup.sql` | `usage_daily_rollup` 테이블 생성 — `(usage_date, project_tag, model, api_key_id)` UNIQUE NULLS NOT DISTINCT + 날짜 인덱스 |
| V6 | `V6__cost_anomaly.sql` | `cost_anomaly` 테이블 생성 — `(usage_date, scope, scope_key)` UNIQUE NULLS NOT DISTINCT + 날짜 인덱스 |

> **데모 데이터**: `scripts/seed-demo.sh` — `docker compose up` 후 실행하면 모델 단가 재시드, 다수 API 키를 가진 데모 유저(1명은 키 2개), 약 90일에 걸친 ~250건의 사용량 이벤트, DAILY/WEEKLY/MONTHLY/YEARLY 4종 예산을 반복 재현 가능하게 적재한다.

### 4.4 인덱스 설계 및 이유

| 인덱스 / 제약 | 테이블 | 종류 | 이유 |
|---|---|---|---|
| `uq_usage_event_event_id` | usage_event | UNIQUE | **멱등 수집** — 동일 `event_id` 재전송 시 INSERT 충돌로 중복 차단 |
| `idx_usage_event_project_tag_occurred_at` | usage_event | 복합 | 프로젝트별 시계열 집계·필터(`GET /usage?project=…`)의 인덱스 스캔 |
| `idx_usage_event_model_occurred_at` | usage_event | 복합 | 모델별 시계열 집계(`groupBy=model`) |
| `idx_usage_event_api_key_occurred` | usage_event | 복합 | API 키별 귀속 집계(`groupBy=apiKey`·`user`) — V4 추가 |
| `uq_model_price_provider_model_from` | model_price | UNIQUE | 시점 가격 조회 — `(provider, model, effective_from)`로 발생 시각 유효 단가 결정 |
| `uq_budget_active_scope_project_period` | budget | **부분 UNIQUE** (`WHERE active=TRUE`) | 동일 `(scope, project_tag, period)`에 **활성 예산 1개**만 허용. 비활성 이력은 다수 허용 |
| `uq_budget_usage_budget_period` | budget_usage | UNIQUE | **원자적 UPSERT 타깃** — `ON CONFLICT (budget_id, period_start)` 충돌 지점 |
| `uq_alert_budget_period_level` | alert | UNIQUE | **정확히-1회 알림** — `(budget_id, period_start, level)`로 레벨당 단 1건 보장 |
| `uq_usage_daily_rollup` | usage_daily_rollup | UNIQUE NULLS NOT DISTINCT | `(usage_date, project_tag, model, api_key_id)` — 멱등 재계산의 UPSERT 타깃 (V5) |
| `idx_usage_daily_rollup_date` | usage_daily_rollup | 단순 | 날짜 범위 스캔 — 이상 탐지·예측이 읽는 주요 경로 |
| `uq_cost_anomaly` | cost_anomaly | UNIQUE NULLS NOT DISTINCT | `(usage_date, scope, scope_key)` — 탐지 실행 멱등성, 중복 행 방지 (V6) |
| `idx_cost_anomaly_date` | cost_anomaly | 단순 | 날짜별 이상 목록 조회 |

### 4.5 금액 정밀도
모든 금액 컬럼(`cost`, `*_price_per_1k`, `limit_amount`, `accumulated_cost`)은 **`DECIMAL(18,6)`** 이며, 코드에서도 `BigDecimal` + `RoundingMode.HALF_UP`만 사용한다. 부동소수점(`float`/`double`)은 비용 경로에 일절 사용하지 않는다. 시각 컬럼은 전부 `TIMESTAMPTZ`(UTC 저장).

---

## 5. API 설계

### 5.1 엔드포인트 목록

| Method | Path | 인증 | 설명 | 주요 상태코드 |
|---|---|---|---|---|
| POST | `/auth/login` | 공개 | 이메일·비밀번호 → JWT 발급 | 200 / 401 |
| POST | `/usage-events` | `X-Api-Key` (SERVICE) | 사용량 수집(멱등) | 201 / 200(중복) / 400 / 401 |
| GET | `/usage-events` | JWT (VIEWER↑) | 이벤트 목록(페이지네이션) | 200 |
| GET | `/usage` | JWT (VIEWER↑) | 기간·그룹 집계 | 200 / 400 |
| POST | `/model-prices` | JWT (ADMIN) | 가격 등록 (이력 신규 행, 중복 시 409) | 201 / 409 |
| PUT | `/model-prices/{provider}/{model}` | JWT (ADMIN) | 모델 현재 단가 설정/교체 — 멱등 upsert(`ON CONFLICT` 당일 1행) | 200 |
| POST | `/model-prices/sync` | JWT (ADMIN) | 단가 자동 동기화(LiteLLM) | 200 |
| GET | `/model-prices` | JWT (VIEWER↑) | 가격 목록(모델별 최신가) | 200 |
| POST | `/budgets` | JWT (ADMIN) | 예산 생성 | 201 / 409(중복 활성) |
| GET | `/budgets` | JWT (VIEWER↑) | 예산 목록 | 200 |
| PATCH | `/budgets/{id}` | JWT (ADMIN) | 예산 수정 | 200 / 404 |
| DELETE | `/budgets/{id}` | JWT (ADMIN) | 예산 비활성 | 204 / 404 |
| GET | `/alerts` | JWT (VIEWER↑) | 알림 목록 | 200 |
| GET | `/budgets/forecast` | JWT (VIEWER↑) | 예산 소진율 예측 (선형 run-rate) | 200 |
| GET | `/usage/anomalies` | JWT (VIEWER↑) | 이상 비용 목록 (z-score) | 200 |
| POST | `/usage/anomalies/detect` | JWT (ADMIN) | 이상 탐지 수동 실행 | 200 |
| POST | `/usage/rollup/recompute` | JWT (ADMIN) | 일별 롤업 전체 재계산 | 200 |

### 5.2 요청/응답 예시

#### ① 사용량 수집 — `POST /usage-events` (신규)
```http
POST /usage-events HTTP/1.1
X-Api-Key: 7f3c…(시드 시 콘솔에 출력된 원문 키)
Content-Type: application/json

{
  "eventId": "evt-2026-06-24-0001",
  "provider": "anthropic",
  "model": "claude-3-5-sonnet",
  "inputTokens": 1500,
  "outputTokens": 320,
  "projectTag": "chatbot-prod",
  "occurredAt": "2026-06-24T10:15:30Z"
}
```
```http
HTTP/1.1 201 Created
Content-Type: application/json

{
  "id": 1024,
  "eventId": "evt-2026-06-24-0001",
  "provider": "anthropic",
  "model": "claude-3-5-sonnet",
  "inputTokens": 1500,
  "outputTokens": 320,
  "cost": 0.009300,
  "unpriced": false,
  "projectTag": "chatbot-prod",
  "occurredAt": "2026-06-24T10:15:30Z",
  "createdAt": "2026-06-24T10:15:31.123Z"
}
```
> **멱등성**: 동일 `eventId`로 재전송하면 새 행을 만들지 않고 **`200 OK`** 로 기존 리소스를 그대로 반환한다(비용 이중 계상 없음). 가격 미등록 모델이면 `cost: 0.000000`, `unpriced: true`로 저장되어 거부되지 않는다.

#### ② 집계 조회 — `GET /usage`
```http
GET /usage?from=2026-06-01T00:00:00%2B09:00&to=2026-06-08T00:00:00%2B09:00&groupBy=day&tz=Asia/Seoul
Authorization: Bearer <JWT>
```
```http
HTTP/1.1 200 OK

[
  { "key": "2026-06-01", "date": "2026-06-01", "model": null, "project": null, "totalCost": 3.210000, "inputTokens": 410000, "outputTokens": 95000, "eventCount": 22, "unpricedCount": 0 },
  { "key": "2026-06-02", "date": "2026-06-02", "model": null, "project": null, "totalCost": 5.470000, "inputTokens": 690000, "outputTokens": 150000, "eventCount": 31, "unpricedCount": 1 }
]
```
> `totalCost`는 **`unpriced=false` 행만** 합산하고, `unpricedCount`로 미가격 건수를 별도 노출한다.

**다차원 그룹(운영 드릴다운).** `groupBy`는 쉼표로 구분한 **순서 있는 차원 조합**을 받는다. 시간 버킷 토큰(`day` · `week` · `month`)은 **상호 배타적**(두 개 이상 지정 시 `400`)이며, 비-시간 차원(`model` · `project` · `user` · `apiKey`)과 자유롭게 조합된다. 선택된 차원만 응답 행의 `date`/`model`/`project` 슬롯에 채워지고 나머지는 `null`이며, `key`는 선택 차원 값을 `'|'`로 결합한 합성 키(단일 차원이면 그 값)다. 선택적 `model` 필터로 특정 모델만 좁혀 볼 수 있다.

**시간 버킷 상세**
| 토큰 | SQL 변환 | 시작 기준 |
|---|---|---|
| `day` | `date_trunc('day', occurred_at AT TIME ZONE :tz)` | 해당 일 자정 |
| `week` | `date_trunc('week', occurred_at AT TIME ZONE :tz)` | **월요일** 자정 |
| `month` | `date_trunc('month', occurred_at AT TIME ZONE :tz)` | **1일** 자정 |

응답 시간 필드는 버킷 시작 날짜(`yyyy-MM-dd` 포맷의 `date` 필드)로 동일하다.

```http
GET /usage?from=…&to=…&groupBy=day,model&tz=Asia/Seoul         # 일별 × 모델 (스택 차트)
GET /usage?from=…&to=…&groupBy=week,model&tz=Asia/Seoul        # 주별 × 모델
GET /usage?from=…&to=…&groupBy=month,user&tz=Asia/Seoul        # 월별 × 유저
GET /usage?from=…&to=…&groupBy=project,model                   # 프로젝트 × 모델
GET /usage?from=…&to=…&groupBy=day,model&project=alpha         # 특정 프로젝트 드릴다운
GET /usage?from=…&to=…&groupBy=day,model&project=(untagged)    # 태그 없는 사용량 드릴다운 (project_tag IS NULL)
```
> **`(untagged)` 센티넬**: `groupBy=project` 응답에서 태그 없는(`project_tag IS NULL`) 버킷은 `COALESCE` 로 `(untagged)` 라벨을 받는다. 프론트가 이 라벨을 그대로 `project` 필터로 되돌려 보내면 서비스는 이를 `project_tag IS NULL` 로 해석한다(센티넬은 동등 비교가 아닌 NULL 필터로 매핑). 그 외 비-null 값은 `project_tag = :projectTag` 바인딩으로 필터한다.
```http
HTTP/1.1 200 OK

[
  { "key": "2026-06-01|gpt-4o",  "date": "2026-06-01", "model": "gpt-4o",            "project": null, "totalCost": 2.100000, "inputTokens": 280000, "outputTokens": 60000, "eventCount": 14, "unpricedCount": 0 },
  { "key": "2026-06-01|claude-3-5-sonnet", "date": "2026-06-01", "model": "claude-3-5-sonnet", "project": null, "totalCost": 1.110000, "inputTokens": 130000, "outputTokens": 35000, "eventCount": 8, "unpricedCount": 0 }
]
```
> **인젝션 안전성**: `groupBy` 문자열은 `UsageAggregationGroupBy` 열거형으로만 매핑되어 **고정 SQL 조각**으로 치환된다(원문자열 SQL 미주입). 미허용·중복 시간 버킷·빈 차원은 `400`. `tz`·`project`·`model` 값은 전부 바인딩 파라미터로 전달한다. 동적 `GROUP BY`는 선택 차원의 SELECT 슬롯 ordinal 로 구성하며, `project`는 `COALESCE(project_tag,'(untagged)')` 라벨을 사용한다.

#### ② -a. 키/유저 귀속 조회 — `GET /usage?groupBy=apiKey`
```http
GET /usage?from=2026-06-01T00:00:00Z&to=2026-06-30T23:59:59Z&groupBy=apiKey
Authorization: Bearer <JWT>
```
```http
HTTP/1.1 200 OK

[
  { "key": "1", "apiKey": "1", "date": null, "model": null, "project": null,
    "totalCost": 286.500000, "inputTokens": 15000000, "outputTokens": 3200000, "eventCount": 9, "unpricedCount": 0 },
  { "key": "2", "apiKey": "2", "date": null, "model": null, "project": null,
    "totalCost": 202.005000, "inputTokens": 10000000, "outputTokens": 2100000, "eventCount": 8, "unpricedCount": 0 }
]
```
> `apiKey` 값은 `usage_event.api_key_id`(숫자 id). `groupBy=user`로 바꾸면 `api_key.user_id` 단위로 집계된다. 현재 `GET /usage`에는 `apiKey`/`user` 필터가 없어 드릴다운은 지원되지 않는다.

#### ② -b. 예산 소진율 예측 — `GET /budgets/forecast`
```http
GET /budgets/forecast
Authorization: Bearer <JWT>
```
```http
HTTP/1.1 200 OK

[
  {
    "budgetId": 1,
    "scope": "GLOBAL",
    "projectTag": null,
    "limitAmount": 500.000000,
    "accumulatedCost": 488.505000,
    "elapsedFraction": 0.8065,
    "projectedTotal": 604.850000,
    "projectedRatio": 1.2097,
    "projectedExceedDate": "2026-06-20",
    "status": "OVER_BUDGET"
  }
]
```
> `status ∈ {ON_TRACK, AT_RISK, OVER_BUDGET}` — 임계 0.80/1.00(알림 임계와 동일). 기간 내 초과가 예상되지 않으면 `projectedExceedDate=null`. 기존 `alert`는 사후 반응이고 예측은 선제적 경보다.

#### ② -c. 이상 비용 목록 — `GET /usage/anomalies`
```http
GET /usage/anomalies
Authorization: Bearer <JWT>
```
```http
HTTP/1.1 200 OK

[
  {
    "id": 1,
    "usageDate": "2026-06-21",
    "scope": "MODEL",
    "scopeKey": "gpt-4o-mini",
    "observed": 18.000000,
    "baseline": 4.330000,
    "zScore": 23.67,
    "detectedAt": "2026-06-25T00:01:00Z"
  },
  {
    "id": 2,
    "usageDate": "2026-06-18",
    "scope": "PROJECT",
    "scopeKey": "project-beta",
    "observed": 9.800000,
    "baseline": 3.210000,
    "zScore": 4.44,
    "detectedAt": "2026-06-25T00:01:00Z"
  }
]
```
> z-score = `(observed − 14일 이동평균) / 표본표준편차`. 기본 window=14, minPrior=3, threshold=3.0. 데모 시드에는 2건이 감지된다: MODEL 스코프 `gpt-4o-mini` 스파이크(z≈23.67, 주입된 이상치)와 PROJECT 스코프 `project-beta` 기존 스파이크(z≈4.44).

#### ③ 로그인 — `POST /auth/login`
```http
POST /auth/login
Content-Type: application/json

{ "email": "admin@tokenledger.local", "password": "adminpass123" }
```
```http
HTTP/1.1 200 OK

{ "token": "eyJhbGciOiJIUzI1NiJ9…", "role": "ADMIN" }
```

> **데모 시드 계정**
> - ADMIN: `admin@tokenledger.local` / `adminpass123`
> - VIEWER: `viewer@tokenledger.local` / `viewerpass123`

#### ④ 예산 생성 — `POST /budgets` (ADMIN)
```http
POST /budgets
Authorization: Bearer <ADMIN JWT>
Content-Type: application/json

{ "scope": "PROJECT", "projectTag": "chatbot-prod", "period": "MONTHLY", "limitAmount": 500.00, "currency": "USD" }
```
```http
HTTP/1.1 201 Created

{ "id": 1, "scope": "PROJECT", "projectTag": "chatbot-prod", "period": "MONTHLY",
  "limitAmount": 500.000000, "currency": "USD", "active": true,
  "accumulatedCost": 123.456000,
  "createdAt": "2026-06-24T09:00:00Z", "updatedAt": "2026-06-24T09:00:00Z" }
```
> `period ∈ {DAILY, WEEKLY, MONTHLY, YEARLY}`. 기간별 경계 계산(`periodStart`/`periodEnd`)은 `BudgetPeriod` 열거형이 단일 진실 원천으로 담당하며, 누적·예측·알림이 모두 이를 따른다. 동일 `(scope, projectTag, period)` 조합에 이미 활성 예산이 있으면 **`409 Conflict`** — 부분 유니크 인덱스 `uq_budget_active_scope_project_period (scope, COALESCE(project_tag,''), period) WHERE active=TRUE`로 보장. GLOBAL 스코프는 4개 기간별로 각각 최대 1개씩, 각 프로젝트 태그도 마찬가지로 기간별 최대 1개 활성 예산을 가질 수 있다.

#### ⑤ 알림 목록 — `GET /alerts`
```http
HTTP/1.1 200 OK

[
  { "id": 5, "budgetId": 1, "periodStart": "2026-06-01T00:00:00Z", "level": "WARN",     "firedAt": "2026-06-24T10:15:31Z" },
  { "id": 6, "budgetId": 1, "periodStart": "2026-06-01T00:00:00Z", "level": "CRITICAL", "firedAt": "2026-06-25T08:02:10Z" }
]
```
> 누적 비율이 80% 도달 시 `WARN`, 100% 도달 시 `CRITICAL`. 두 레벨은 독립 평가되며 각각 정확히 1건만 발행된다.

---

## 6. AI 도구 활용 내역

### 6.1 어떤 도구를 어떤 목적으로
| 도구 | 목적 |
|---|---|
| **Claude Code** | PRD/PLAN 문서화, 모노레포 스캐폴딩, 도메인(`usage`/`pricing`/`budget`/`alert`/`auth`) 구현, 테스트 작성, 반복 구현 루프 운영 |
| **Context7 (MCP)** | Spring Boot 3.5.x · `jjwt` · Testcontainers · springdoc 등 **버전별 최신 API 검증** (학습 데이터의 구버전 시그니처 오류 방지) |

### 6.2 사람이 지시·검토·결정한 부분과 이유
코드 생성은 Claude Code로 진행하되, **정합성·동시성처럼 틀리면 치명적인 지점은 요건을 명시적으로 지시하고 생성된 코드를 직접 검토하여 설계를 확정**했다. 즉 AI는 *구현*을, 사람은 *요건 정의·설계 판단·검토*를 담당했다.

| 지점 | 지시한 요건 / 검토에서 확인·결정한 점 | 이유 |
|---|---|---|
| 비용 산정 | "금액에 부동소수점 금지"를 지시 → `BigDecimal` + `DECIMAL(18,6)` + HALF_UP 적용을 확인 | 금액 오차·반올림 편향 제거 |
| 예산 누적 | "동시 수집에도 합계 유실 없을 것"을 요건으로 지시 → `INSERT … ON CONFLICT … RETURNING` 단일 SQL 채택을 검토·확인 | lost-update 방지 |
| 정확히-1회 알림 | "동시에 임계를 넘겨도 알림은 레벨당 1건"을 지시 → DB `UNIQUE` + `ON CONFLICT DO NOTHING` 방식 확인 | 중복 알림 차단 |
| `AlertInserter` 분리 | 트랜잭션 전파 동작을 검토하다 self-invocation 문제를 식별 → 별도 빈 + `REQUIRES_NEW`로 교정 결정 | Spring AOP 프록시 미개입 회피 |
| 멱등 수집 | "재시도가 비용을 이중 계상하지 않을 것"을 지시 → check-then-insert + `DataIntegrityViolationException` 폴백 확인 | 동시 신규 INSERT 경합까지 안전 |
| 미가격 모델 | "가격 미등록 모델도 거부하지 말 것"을 지시 → `unpriced=true` 저장 + 집계 합산 제외 확인 | 데이터 유실·합계 왜곡 방지 |
| 시간대 | "저장은 UTC, 집계는 TZ 파라미터"를 지시 → `timestamptz` + `date_trunc(… AT TIME ZONE :tz)` 확인 | 저장/표시 분리, 집계 일관성 |
| API 키 인증 | "수집 경로만 키 인증으로 분리"를 지시 → `shouldNotFilter` 스코프 제한 + 서블릿 자동등록 비활성 확인 | 인증 경로 분리, 이중 적용 방지 |
| 키/유저 귀속 | "수집 시 인증된 키 id를 이벤트에 기록"을 지시 → `ApiKeyAuthenticationFilter` `details` 전파 + `UsageEventService.ingest(request, apiKeyId)` 시그니처 확인 | 기존 수집 경로 최소 수정으로 귀속 추적 |
| 동적 SQL 슬롯 확장 | "apiKey/user 차원 추가 시 SQL 인젝션 안전성 유지"를 요건으로 지시 → 고정 슬롯 ordinal(1~6) + 열거형 매핑 방식 확인 | 차원 추가에도 문자열 직주입 없음 |
| 일별 롤업 디커플링 | "수집 경로를 수정하지 않고 롤업을 구현"을 지시 → `ApplicationReadyEvent` 기동 러너 + `@Scheduled` 야간 cron, 스탈리니스 트레이드오프 문서화 결정 | OLAP/OLTP 분리, 수집 경로 지연 영향 없음 |
| 예측 순수 함수 | "예측 로직을 순수 함수(`BudgetForecastCalculator`)로 격리"를 지시 → 마이그레이션 없이 기존 `budget`·`budget_usage` 읽기 전용 확인 | 테스트 용이성, DB 변경 없음 |
| 이상 탐지 통계 선택 | "ML 없이 설명 가능한 통계 방식 사용"을 지시 → trailing z-score, `AnomalyDetector` 순수 클래스 분리 + UPSERT 멱등성 확인 | 결과 설명 가능, 재실행 안전 |

### 6.3 직접 수정 코드 예시

아래 두 사례는 6.2 표의 항목 중 AI가 생성한 초안과 사람이 수정한 실제 코드의 차이가 가장 명확한 것들이다. **AI 초안**은 도구가 처음 생성한 전형적인 구현 패턴(대표 예시)이며, **수정 후**는 실제 코드베이스에 존재하는 코드를 파일 경로와 함께 인용한 것이다.

#### 사례 1 — 멱등 수집: 단순 INSERT → check-then-insert + 동시 경합 폴백

**AI 초안** (전형적 생성 패턴 — `eventId` UNIQUE 위반 시 HTTP 500 전파):

```java
@Transactional
public UsageEvent ingest(UsageEventRequest request) {
    UsageEvent event = new UsageEvent(request.eventId(), ...);
    return usageEventRepository.save(event); // 중복 시 DataIntegrityViolationException 전파
}
```

**수정 후** (`backend/src/main/java/com/tokenledger/usage/UsageEventService.java`, 56-104행):

```java
// 1단계: 기존 이벤트 조회 (check-then-insert)
Optional<UsageEvent> existing = usageEventRepository.findByEventId(request.eventId());
if (existing.isPresent()) {
    return new IngestResult(existing.get(), false); // 순차 중복: 즉시 반환
}
// ... 비용 산정 ...
try {
    saved = usageEventRepository.save(event);
    isNewEvent = true;
} catch (DataIntegrityViolationException ex) {
    // 동시 INSERT 경합으로 UNIQUE 위반 — 기존 행을 조회하여 반환
    return usageEventRepository.findByEventId(request.eventId())
            .map(e -> new IngestResult(e, false))
            .orElseThrow(() -> ex);
}
```

**이유:** 단순 INSERT는 SDK·클라이언트 재시도 시 비용을 이중 계상하고 HTTP 500을 반환한다. check-then-insert로 순차 중복을 차단하고, `DataIntegrityViolationException` 폴백으로 동시 경합 상황까지 안전하게 처리한다. `UsageEventIngestionTest`(멱등 N중복=1행)에서 검증.

#### 사례 2 — 정확히-1회 알림: JPA save → JDBC `ON CONFLICT DO NOTHING`

**AI 초안** (전형적 생성 패턴 — JPA 기반 check-then-insert, 동시성 취약):

```java
@Transactional
public void tryInsert(Budget budget, OffsetDateTime periodStart, String level) {
    if (!alertRepository.existsByBudgetAndPeriodStartAndLevel(budget, periodStart, level)) {
        alertRepository.save(new Alert(budget, periodStart, level)); // UNIQUE 위반 시 EntityManager 오염
    }
}
```

**수정 후** (`backend/src/main/java/com/tokenledger/alert/AlertInserter.java`, 25-46행):

```java
private static final String INSERT_SQL = """
        INSERT INTO alert (budget_id, period_start, level, fired_at)
        VALUES (?, ?, ?, NOW())
        ON CONFLICT ON CONSTRAINT uq_alert_budget_period_level DO NOTHING
        """;

public void tryInsert(Budget budget, OffsetDateTime periodStart, String level) {
    jdbcTemplate.update(INSERT_SQL, budget.getId(), periodStart, level);
}
```

**이유:** JPA `save`는 UNIQUE 위반 시 `EntityManager` 세션을 오염시켜 호출자 트랜잭션에 `UnexpectedRollbackException`을 전파한다. check-then-insert도 두 스레드가 동시에 "존재하지 않음"을 확인하면 중복 INSERT가 발생한다. JDBC `ON CONFLICT DO NOTHING`은 예외 없이 중복을 무시하므로 10스레드 동시 수집에서도 알림이 레벨당 정확히 1건만 삽입된다. `BudgetConcurrencyIntegrationTest`(10스레드 동시 수집→알림 정확히 1회)에서 검증.

---

## 7. 미완성 또는 개선하고 싶은 점

### 7.1 시간이 더 있었다면 추가했을 것
- **외부 알림 채널** — 현재 인앱 `alert` 레코드 기록까지 지원. Slack/Email 연동은 범위 외(향후 확장).
- **멀티 통화·환율** — 현재 USD 고정. 타 통화 환율 변환은 향후 과제.
- **이상 탐지 고도화** — 현재는 trailing z-score(통계 기반). ML 기반 계절성 모델, 다변량 상관 탐지는 향후 과제.
- **토큰 종류 세분화 과금** — 수집 필드를 `cachedInputTokens`/`reasoningTokens` 등으로 확장하고 단가 테이블에 캐시·추론 티어를 추가하면 정밀 과금이 가능하다.

### 7.2 현재 설계의 한계
- **멀티테넌시 부재** — 데이터 격리는 사용자/조직이 아니라 **`projectTag` 차원**으로만. VIEWER는 "내 것"이 아니라 (프로젝트로 거를 수 있는) 전체를 읽는다.
- **미가격 이벤트의 비용 누락** — `unpriced` 건은 비용 0으로 집계되어, 가격 등록 전 구간은 실제 비용이 과소 표시될 수 있다.
- **알림은 인앱 기록만** — 실시간 푸시/외부 통지 없음.
- **비동기·대용량 수집 미지원** — 동기 처리. 큐 기반 수집은 향후 과제.
- **귀속 드릴다운 미지원** — `GET /usage`에 `apiKey`/`user` 필터가 없어 API 키·유저별 집계는 전체 합산 바 리스트로만 표시된다. 필터 추가 시 project 드릴다운과 동일한 수준으로 확장 가능하다.
- **롤업 스탈리니스** — `usage_daily_rollup`은 수집 경로와 디커플링되어 자정 스케줄 또는 재시작 전까지 최대 1일의 지연이 발생한다. 예측·이상 탐지는 롤업 기준으로 동작하므로 당일 이벤트는 반영 전일 수 있다.
- **토큰 종류 단일화** — 수집 스키마가 `inputTokens`/`outputTokens` 2종만 받아, 단가가 다른 캐시(read/write)·추론(reasoning) 토큰을 구분하지 못한다. provider가 응답에 세분 제공(예: Anthropic `cache_read_input_tokens`, OpenAI reasoning tokens)해도 일반 input/output 단가로 뭉뚱그려져 비용이 부정확해질 수 있다.

---

## 부록 A. 테스트 현황
Testcontainers(PostgreSQL 16) 기반 통합·단위 테스트 **120개**(16개 테스트 클래스) — `./gradlew test` 실제 실행 검증(실패·에러 0; `RepositorySmokeTest` 2건은 실행 모드 가정에 따라 조건부 skip, 공통 베이스 `PostgresContainerBase` 제외) — 운영과 **동일 DB 엔진(PostgreSQL 16)**에서 검증. 단, 테스트는 전용 격리 DB(`tokenledger_test`)에서만 실행되며, 라이브 `tokenledger` DB를 절대 사용하지 않는다. 외부 Postgres 모드(`TEST_DATASOURCE_URL` 환경변수 지정, 예: Docker-in-Gradle)에서는 해당 URL을 사용하고, 미설정 시 Testcontainers가 `tokenledger_test` DB를 자동으로 기동한다. 통합 테스트는 `deleteAll` 을 호출하므로 라이브 DB 연결 시 데모 데이터가 삭제될 수 있다.

| 테스트 클래스 | 개수 | 검증 내용 |
|---|---|---|
| `UsageAggregationIntegrationTest` | 23 | 단일/다차원 `groupBy` day·model·project, **apiKey·user 귀속**, UTC↔Asia/Seoul 버킷팅, model 필터, **`(untagged)` NULL 드릴다운**, 잘못된 tz·역전 기간 400, 페이지네이션 |
| `UsageAggregationGroupByTest` | 19 | `groupBy` 다차원 파싱·순서 유지·공백 허용, 미허용/중복/빈값/대소문자 `400`, 불변 리스트, apiKey·user 차원 |
| `BudgetPeriodTest` | 13 | `BudgetPeriod` enum — DAILY/WEEKLY/MONTHLY/YEARLY 4종 문자열 매핑(대소문자 무시) 및 기간 윈도우 계산 |
| `BudgetForecastCalculatorTest` | 11 | 선형 run-rate 예측 단위 로직 — `projectedTotal`/`elapsedFraction`, 상태 전환, `projectedExceedDate` |
| `AuthSecurityIntegrationTest` | 10 | JWT 로그인 정상/실패, API 키 정상/실패, 역할별(ADMIN/VIEWER/SERVICE) 접근 제어 |
| `AnomalyDetectorTest` | 10 | z-score 계산 단위 — 평평한 trailing + 급등 관측치 → 큰 양의 z, 임계값·minPrior 경계 |
| `BudgetConcurrencyIntegrationTest` | 6 | CRUD, 중복 활성 예산 409, **10스레드 동시 수집→알림 정확히 1회**, 멱등 재수집 |
| `BudgetPeriodAccumulationIntegrationTest` | 6 | 회귀 — 주기별 활성 예산 매칭 시 현재 버킷에 `accumulatedCost` 누적 |
| `ModelPriceOverrideIntegrationTest` | 4 | `PUT /model-prices/{provider}/{model}` 단가 오버라이드 — 신규 생성(200)·같은 바디 멱등(행 1개)·단가 갱신·VIEWER 403 |
| `UsageEventIngestionTest` | 3 | 멱등(N중복=1행), 가격 기반 비용 산정, 미가격 처리 |
| `UsageRollupServiceIntegrationTest` | 3 | `recomputeAll` 멱등성, rollup = raw GROUP BY 일치, unpriced 비용 제외 |
| `ModelPriceSyncServiceTest` | 3 | LiteLLM 토큰당 단가 ×1000 → 1K당 단가 변환·저장, 프로바이더 필터링 |
| `BudgetRequestValidationTest` | 3 | 예산 요청 검증 — period 4종 통과, 잘못된 값 거부 |
| `BudgetForecastIntegrationTest` | 2 | 선형 예측 통합 — OVER_BUDGET 상태 + 투영 ≈ 2배 + 기간 내 초과일 |
| `AnomalyDetectionServiceIntegrationTest` | 2 | `detectAll` — GLOBAL/PROJECT/MODEL 스코프 이상치 행 생성, 멱등 |
| `RepositorySmokeTest` | 2 | 영속성/시점 가격 조회 스모크 (실행 모드에 따라 조건부 skip) |

> **프론트엔드 테스트**: Vitest + React Testing Library 기반 단위·컴포넌트 테스트 **31개** — `src/lib` 유틸(granularity·budget), `useCollapsibleList` 훅, `FilterChip`/`ShowMoreButton` 컴포넌트. 실행: `cd frontend && npm run test`.

---

## 부록 B. 프론트엔드 컴포넌트 아키텍처

React 19 + Vite + TypeScript + Tailwind CSS로 구성된 SPA 대시보드. TanStack Query v5로 서버 상태를 관리하고, Recharts로 차트를 렌더링한다.

### B.1 주요 섹션 컴포넌트

| 컴포넌트 | 역할 |
|---|---|
| `FilterBar` | 날짜 범위 프리셋(최근 7일 / 30일 / 90일 / 이번 달 / 지난 달) + 수동 날짜 입력 |
| `GranularityToggle` | 일/주/월 집계 단위 토글. `src/lib/granularity.ts`에 옵션 정의. 세 개의 시계열 차트를 동시에 구동 |
| `DailyModelStackedChart` | `groupBy=<bucket>,model` 쿼리 기반 시간×모델 스택 차트 |
| `DailyUserStackedChart` | `groupBy=<bucket>,user` 쿼리 기반 시간×유저 스택 차트 |
| `UserKeyBreakdownSection` | `groupBy=user,apiKey` 단일 쿼리로 유저→API 키 계층 드릴다운. 유저 행 클릭 시 하위 키 목록 펼침 |
| `ProjectBreakdownSection` | 프로젝트별 비용 바 리스트. 클릭 시 해당 프로젝트의 일별×모델 드릴다운 + 유저별 드릴다운 제공 |
| `BudgetSection` | 예산 생성 폼(scope / projectTag / 기간 드롭다운: 일/주/월/연) + 예산 목록. **소진율 내림차순 정렬 · 상태 필터 칩(초과/경고/정상) · 상위 N건 접기** |
| `BudgetForecastSection` | 예산별 소진율 예측 카드(상태 배지, 예상 초과일). 카드에 **기간 배지(일/주/월/연)** 표시. GLOBAL 월별 예산 기준 누적/예상 ComposedChart |
| `AnomalySection` | 비용 이상치 피드. **z-score 내림차순 정렬 · 심각도 필터 칩(심각/경고/주의) · 상위 N건 접기** |
| `AlertsTable` | 예산 초과 알림 테이블. **최신순 정렬 · 수준 필터 칩(초과/경고) · 상위 N건 접기 · 스크롤 시 헤더 고정** |

### B.2 공유 유틸리티 · UI 프리미티브

| 파일 | 역할 |
|---|---|
| `src/lib/granularity.ts` | 집계 단위(day/week/month) 레이블·값 정의. `GranularityToggle`과 시계열 컴포넌트가 공유 |
| `src/lib/budget.ts` | 예산 기간(DAILY/WEEKLY/MONTHLY/YEARLY) 레이블·드롭다운 옵션 정의 |
| `src/hooks/useCollapsibleList.ts` | "상위 N건 + 전체 보기(스크롤 캡)" 접기 로직. 예산·알림·이상치 피드가 공유해 목록이 무한정 길어지는 것을 방지 |
| `src/components/FilterChip.tsx` · `ShowMoreButton.tsx` | 상태/심각도 필터 칩 · 전체보기·접기 토글 버튼. 세 피드가 동일한 상호작용을 공유 |
