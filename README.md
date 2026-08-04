# TokenLedger

LLM API 사용량·비용 추적 + 예산 알림 대시보드

![Java](https://img.shields.io/badge/Java-21_LTS-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.x-6DB33F?logo=springboot&logoColor=white)
![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)
![Vite](https://img.shields.io/badge/Vite-6.x-646CFF?logo=vite&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5.8-3178C6?logo=typescript&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose_V2-2496ED?logo=docker&logoColor=white)

> Java 21 + Spring Boot 3.5.x / React 19 + Vite / PostgreSQL 16 / Docker.

> 📄 **설계 문서는 [`docs/DESIGN.md`](docs/DESIGN.md) 를 보세요** — 서비스 개요·스택 근거·시스템 구성도·DB 설계(ERD)·API 예시·AI 활용·한계까지 한 파일에 정리되어 있습니다.

---

## 사전 요구사항

| 도구 | 버전 |
|---|---|
| Docker Desktop | 4.x 이상 (Engine 24+) |
| Docker Compose | V2 (`docker compose` 명령) |

로컬 개발 모드(선택)를 위한 추가 요구사항:

| 도구 | 버전 |
|---|---|
| Java | 21 (LTS) |
| Gradle | 8.10+ |
| Node.js | 22 LTS |

---

## 빠른 시작 (Docker — 권장 경로)

```bash
# 1. 환경 변수 파일 복사
cp .env.example .env

# 2. 전체 스택 빌드 및 실행
docker compose up --build

# 백그라운드 실행 원하는 경우
docker compose up --build -d

# 3. 데모 데이터 적재 (선택 — 대시보드를 바로 보려면 실행)
bash scripts/seed-demo.sh
```

> `seed-demo.sh`는 반복 실행에 안전(멱등)하다. 모델 단가 재시드, 다수 API 키를 가진 데모 유저(1명은 키 2개), 약 90일에 걸친 ~250건의 사용량 이벤트, DAILY/WEEKLY/MONTHLY/YEARLY 4종 예산을 적재한다.

### 접속 URL

| 서비스 | URL |
|---|---|
| 프론트엔드 대시보드 | http://localhost:3000 |
| 백엔드 API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui |
| 헬스체크 | http://localhost:8080/actuator/health |

> Swagger **Authorize** 다이얼로그는 두 스킴을 제공한다 — 대시보드 엔드포인트용 JWT(`bearer-jwt`)와 `POST /usage-events` 수집 전용 `X-Api-Key`(`api-key`). 엔드포인트는 `@Tag`로 그룹화되고 표준 에러 응답(400/401/403, 해당 시 404/409)은 `ErrorResponse` 봉투로 문서화된다.

### 데모 로그인 계정

`seed-demo.sh` 적재 후 `http://localhost:3000` 로그인 화면에서 사용한다(로그인 화면에 역할별 자동 채우기 버튼도 제공).

| 역할 | 이메일 | 비밀번호 | 권한 |
|---|---|---|---|
| 관리자 | `admin@tokenledger.local` | `adminpass123` | ADMIN — 예산/단가 변경, 수동 동기화·이상탐지 실행 |
| 뷰어 | `viewer@tokenledger.local` | `viewerpass123` | VIEWER — 조회 전용 |

> 수집 API(`POST /usage-events`)는 JWT 가 아니라 `X-Api-Key` 헤더로 인증한다. 데모 키는 `seed-demo.sh` 의 `SEED_API_KEY`(기본값 `local-dev-api-key-seed-value-for-testing`).

### 종료

```bash
docker compose down          # 컨테이너만 종료
docker compose down -v       # 컨테이너 + 볼륨 삭제 (DB 초기화)
```

---

## 개발 모드 (핫리로드, 보조 경로)

```bash
# DB 만 컨테이너로 실행
docker compose up db -d

# 백엔드 핫리로드 (별도 터미널)
cd backend
./gradlew bootRun

# 프론트엔드 HMR (별도 터미널)
cd frontend
npm install
npm run dev
```

개발 모드 접속:
- 프론트엔드: http://localhost:5173
- 백엔드: http://localhost:8080

---

## 프로젝트 구조

```
llm-cost-tracker/
├── docker-compose.yml       # 전체 스택 오케스트레이션
├── .env.example             # 환경 변수 템플릿 (커밋됨)
├── .env                     # 로컬 개발 값 (gitignore)
├── docs/
│   ├── DESIGN.md            # ★ 설계 문서 (요구 7항목) — 먼저 보세요
│   ├── PRD.md               # 제품 요구사항
│   └── PLAN.md              # 기술 구현 계획
├── backend/                 # Spring Boot 3.5.3 / Java 21
│   ├── Dockerfile
│   ├── build.gradle.kts
│   └── src/
│       └── main/
│           ├── java/com/tokenledger/
│           │   ├── TokenLedgerApplication.java
│           │   ├── usage/       # P2: 사용량 이벤트 수집
│           │   ├── pricing/     # P2: 가격 카탈로그
│           │   ├── budget/      # P4: 예산 관리
│           │   ├── alert/       # P4: 예산 초과 알림
│           │   ├── auth/        # P5: 인증/인가 (JWT)
│           │   └── common/      # 공통 유틸리티
│           └── resources/
│               ├── application.yml
│               └── db/migration/
│                   ├── V1__baseline.sql
│                   ├── V2__domain.sql
│                   ├── V3__seed_model_prices.sql
│                   ├── V4__usage_attribution.sql
│                   ├── V5__usage_daily_rollup.sql
│                   └── V6__cost_anomaly.sql
└── frontend/                # React 19 + Vite + TypeScript + Tailwind CSS
    ├── Dockerfile
    ├── nginx.conf
    └── src/
        ├── components/      # 재사용 UI 컴포넌트
        ├── hooks/           # 커스텀 훅
        ├── lib/             # 유틸리티
        ├── api/             # API 클라이언트
        └── pages/           # 페이지 컴포넌트
```

---

## 구현 단계 (Phases)

| Phase | 내용 | 상태 |
|---|---|---|
| **P0** | 모노레포 부트스트랩 + Docker Compose | ✅ 완료 |
| **P1** | 도메인 엔티티 + Flyway 스키마 | ✅ 완료 |
| **P2** | 사용량 이벤트 수집 API (멱등) | ✅ 완료 |
| **P3** | 집계 조회 API | ✅ 완료 |
| **P4** | 예산 CRUD + 정확히-1회 알림 | ✅ 완료 |
| **P5** | JWT 인증/인가 | ✅ 완료 |
| **P6** | React 대시보드 (차트, 게이지) | ✅ 완료 |
| **P7** | 설계 문서 마감 | ✅ 완료 |
| **P8** | 분석 기능 확장 (귀속·롤업·예측·이상탐지) | ✅ 완료 |

---

## 단가 자동 동기화 (LLM Pricing Auto-Sync)

모델 단가는 [LiteLLM 카탈로그](https://raw.githubusercontent.com/BerriAI/litellm/main/model_prices_and_context_window.json)에서 자동으로 동기화된다.
`litellm_provider ∈ {openai, anthropic}` + `mode=chat` 모델만 필터링하며, LiteLLM의 토큰당 단가를 × 1000 변환해 **1,000토큰당 USD** 단위로 저장한다.

### 갱신 트리거

| 방식 | 시점 | 설명 |
|---|---|---|
| **Flyway V3 시드** | 최초 DB 마이그레이션 | openai / anthropic 주요 10개 모델 초기 단가 적재 |
| **자동 스케줄** | 매일 06:00 KST | `@Scheduled` cron, 기본 ON. 실패해도 다음 주기에 재시도 |
| **수동 동기화** | 언제든지 | `POST /model-prices/sync` (ADMIN 전용, 대시보드 🔄 버튼) |

### 설정 환경변수

| 환경변수 | 기본값 | 설명 |
|---|---|---|
| `PRICE_SYNC_SOURCE_URL` | LiteLLM 원본 URL | 동기화 소스 |
| `PRICE_SYNC_PROVIDERS` | `openai,anthropic` | 화이트리스트 프로바이더 |
| `PRICE_SYNC_SCHEDULED_ENABLED` | `true` | 자동 스케줄 ON/OFF |
| `PRICE_SYNC_CRON` | `0 0 6 * * *` | cron 표현식 (Spring 6필드) |
| `PRICE_SYNC_ZONE` | `Asia/Seoul` | cron 시간대 |

### 단가 조회

`GET /model-prices` — 인증된 사용자(VIEWER 이상)가 모델별 최신가를 조회할 수 있다. JWT 로그인 후 `Authorization: Bearer <token>` 헤더로 접근.

---

## 사용량 분석 (다차원 집계)

`GET /usage` 한 엔드포인트로 운영 드릴다운을 제공한다. `groupBy` 는 시간 버킷(`day`·`week`·`month`)과 비-시간 차원(`model`·`project`·`user`·`apiKey`)의 **쉼표 구분 순서 조합**을 받는다. 시간 버킷은 상호 배타적(두 개 이상 지정 시 `400`).

| 예시 | 의미 |
|---|---|
| `groupBy=day` | 일별 비용 추세 |
| `groupBy=week` | **주별** 비용 추세 (월요일 시작) |
| `groupBy=month` | **월별** 비용 추세 (1일 시작) |
| `groupBy=model` | 모델별 비용 |
| `groupBy=project` | 프로젝트별 비용 |
| `groupBy=day,model` | 일별 × 모델 (대시보드 스택 차트) |
| `groupBy=week,model` | **주별 × 모델** |
| `groupBy=month,user` | **월별 × 유저** |
| `groupBy=user,apiKey` | 유저 → API 키 계층 드릴다운 |
| `groupBy=project,model` | 프로젝트 × 모델 |
| `groupBy=day,model&project=alpha` | 특정 프로젝트 드릴다운 |
| `groupBy=day,model&project=(untagged)` | **태그 없는** 사용량 드릴다운 (`project_tag IS NULL`) |
| `…&model=gpt-4o` | 특정 모델만 필터 |

- 응답 행은 선택 차원만 채운 `date`/`model`/`project` + 합성 `key` + `totalCost`/`inputTokens`/`outputTokens`/`eventCount`/`unpricedCount`.
- 시간 버킷의 응답 `date` 필드는 버킷 시작 날짜(`yyyy-MM-dd`). `week`는 월요일, `month`는 1일.
- 미허용·중복 시간 버킷·빈 차원, 역전된 기간, 알 수 없는 `tz` 는 `400`. `groupBy` 는 열거형으로만 매핑되어 SQL 에 직접 주입되지 않으며, 값은 모두 바인딩 파라미터다.
- 대시보드: **일/주/월 집계 단위 토글**(`GranularityToggle`) + **모델·유저 스택 차트** + **프로젝트별 비용**(클릭 시 일별×모델·유저 드릴다운, `(untagged)` 포함) + **유저→키 계층 드릴다운**(`UserKeyBreakdownSection`).

---

## 확장 분석 기능

다음 4가지 분석 기능이 추가로 구현되어 있다.

### ④ 키/유저 비용 귀속 (Cost Attribution)

`GET /usage`의 `groupBy` 차원에 `apiKey`·`user` 가 추가되어 어느 API 키·유저가 비용을 유발했는지 귀속할 수 있다.

| groupBy 예시 | 의미 |
|---|---|
| `groupBy=apiKey` | API 키별 비용 합계 |
| `groupBy=user` | 유저별 비용 합계 |

- 수집 시 `ApiKeyAuthenticationFilter`가 인증 키 id를 컨텍스트에 기록 → `UsageEvent.apiKeyId`로 저장.
- 대시보드: `UserKeyBreakdownSection` — `groupBy=user,apiKey` 단일 쿼리로 유저→API 키 계층 드릴다운. 유저 행 클릭 시 하위 키 목록을 펼쳐 보여 준다.

### ③ 일별 사용량 롤업 (Daily Rollup)

`usage_daily_rollup` 테이블에 UTC 일자 단위로 비용·토큰·이벤트 수를 사전 집계하여 OLAP 조회 성능 기반을 마련한다.

- `UsageRollupService.recomputeAll()`: 전체 재계산(멱등) — `DELETE` + `INSERT … SELECT GROUP BY date, project_tag, model, api_key_id`.
- 한계: 수집 경로를 수정하지 않아 재계산 전까지 최대 1일의 스탈리니스가 발생한다(다음 스케줄 또는 재시작 시 반영).
- 트리거: 매일 자정 `@Scheduled` + 앱 기동 시 `ApplicationReadyEvent`.

### ① 예산 소진율 예측 (Budget Burn-Rate Forecast)

`GET /budgets/forecast` — 현재 소진 속도(선형 run-rate)를 기반으로 기간 종료 시 예상 총비용, 예산 초과 예상일, 상태를 반환한다.

| status | 조건 |
|---|---|
| `ON_TRACK` | 예상 소진율 < 80% |
| `AT_RISK` | 예상 소진율 ≥ 80% |
| `OVER_BUDGET` | 예상 소진율 ≥ 100% |

- 대시보드: `BudgetForecastSection` — 예산별 카드(상태 배지, **기간 배지(일/주/월/연)**, 예상 초과일) + GLOBAL 월별 예산 기준 누적/예상 ComposedChart(period_start~period_end 실제 기간 윈도우 반영).

### ② 이상 비용 탐지 (Cost Anomaly Detection)

`GET /usage/anomalies` — z-score 기반 이상 비용을 감지하여 `cost_anomaly` 테이블에 저장하고 목록으로 반환한다.

- 탐지 범위: GLOBAL / PROJECT / MODEL 3개 스코프.
- z-score = `(observed − 14일 평균) / 표준편차`. 기본 임계값 3.0, 최소 선행일 3일.
- 트리거: 매일 자정 롤업 완료 후 `@Scheduled` + 앱 기동 시 실행. ADMIN은 `POST /usage/anomalies/detect`로 수동 실행 가능.
- 대시보드: `AnomalySection` — 이상 비용 피드 리스트(날짜, 스코프, 관측값 vs 기준값, z-score).

---

## 프론트엔드 대시보드 기능

| 기능 | 설명 |
|---|---|
| **날짜 프리셋** | 최근 7일 / 30일 / 90일 / 이번 달 / 지난 달 + 수동 날짜 입력 (`FilterBar`) |
| **집계 단위 토글** | 일 / 주 / 월 버킷 전환 — 세 개의 시계열 차트를 동시에 구동 (`GranularityToggle`) |
| **모델·유저 스택 차트** | 선택 집계 단위 × 모델 / × 유저 스택 바 차트 (`DailyModelStackedChart`, `DailyUserStackedChart`) |
| **유저 → 키 계층 드릴다운** | 유저별 비용 목록에서 유저 행 클릭 시 하위 API 키 비용 펼침 (`UserKeyBreakdownSection`) |
| **프로젝트 드릴다운** | 프로젝트별 비용 바 클릭 시 일별×모델 + 유저별 드릴다운, `(untagged)` 포함 (`ProjectBreakdownSection`) |
| **예산 생성** | scope / projectTag / 기간 드롭다운(일/주/월/연) + 금액 입력 (`BudgetSection`) |
| **예산 소진율 예측** | 예산별 카드에 기간 배지(일/주/월/연) + 상태 배지 + 예상 초과일 표시 (`BudgetForecastSection`) |

---

## 개발 및 테스트

### 테스트 DB 격리

통합 테스트는 반드시 **별도 격리 DB**(`tokenledger_test`)에서 실행해야 한다. 테스트는 `deleteAll`을 호출하므로 라이브 `tokenledger` DB에 연결하면 데모 데이터가 삭제된다.

| 모드 | 설정 |
|---|---|
| **외부 Postgres** (Docker-in-Gradle 등) | `TEST_DATASOURCE_URL` 환경변수에 `tokenledger_test` DB URL 지정 |
| **Testcontainers** (기본) | 환경변수 미설정 시 Testcontainers가 `tokenledger_test` DB를 자동 기동 |

```bash
# 외부 Postgres 모드 예시
TEST_DATASOURCE_URL=jdbc:postgresql://localhost:5432/tokenledger_test ./gradlew test
```

---

## 기술 스택

| 영역 | 선택 | 버전 |
|---|---|---|
| 백엔드 | Spring Boot | 3.5.3 |
| 언어 | Java | 21 (LTS) |
| 빌드 | Gradle (Kotlin DSL) | 8.10 |
| API 문서 | springdoc-openapi | 2.8.9 |
| DB 마이그레이션 | Flyway | Spring Boot BOM 관리 |
| 테스트 | Testcontainers | 1.21.1 |
| 데이터베이스 | PostgreSQL | 16 |
| 프론트엔드 | React | 19 |
| 빌드 도구 | Vite | 6.x |
| 스타일 | Tailwind CSS | 4.x |
| 언어 | TypeScript | 5.8 |

---

## 설계 문서

**👉 [`docs/DESIGN.md`](docs/DESIGN.md) 가 메인 설계 문서입니다.** 서비스 개요, 기술 스택 선택 근거, 시스템 구성도(요청 흐름), DB 설계(ERD·인덱스 근거), API 설계(요청/응답 예시), AI 도구 활용 내역, 미완성·한계의 **7개 항목**을 한 파일에 담고 있습니다.

보조 문서: [`docs/PRD.md`](docs/PRD.md)(제품 요구사항) · [`docs/PLAN.md`](docs/PLAN.md)(구현 계획).
