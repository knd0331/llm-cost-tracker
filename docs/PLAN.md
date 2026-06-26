# TokenLedger — 구현 PLAN

> 선행 문서: [PRD.md](./PRD.md). 본 문서는 기술 스택 결정·아키텍처·구현 단계를 정의하며, 그대로 설계 문서의 §2·§3 뼈대가 된다.

---

## 1. 기술 스택 결정 & 근거 (설계문서 §2)

| 영역 | 선택 | 대안 | 선택 이유 |
|---|---|---|---|
| 언어/런타임 | **Java 21 (LTS)** | Java 17 | 최소 버전(≥17) 충족 + 최신 LTS. record/sealed/pattern matching·virtual thread 활용 |
| 프레임워크 | **Spring Boot 3.5.x** | Spring Boot 4.0(GA), Quarkus | 4.0은 출시됐으나 springdoc·jjwt·Testcontainers 등 생태계 성숙도 고려해 3.5.x. *최신을 알지만 안정성으로 판단* |
| 빌드 | **Gradle (Kotlin DSL)** | Maven | 증분 빌드 빠름, 간결한 DSL |
| DB | **PostgreSQL 16** | H2, MySQL | 부분/표현식 인덱스, `timestamptz`, 정밀 `DECIMAL`, 시계열 집계 함수. 인덱스 설계를 제대로 보여주기 적합 |
| 마이그레이션 | **Flyway** | Liquibase, ddl-auto | 버전드 SQL 마이그레이션 = 재현성. `ddl-auto=validate`로 스키마 드리프트 차단 |
| 영속성 | **Spring Data JPA(Hibernate)** + 집계는 네이티브/JPQL | jOOQ, MyBatis | 표준·생산성. 집계만 네이티브로 인덱스 활용 |
| 인증 | **Spring Security + JWT(jjwt)** | 세션, OAuth2 | 무상태·테스트 용이. 서비스 범위에 적정 |
| API 문서 | **springdoc-openapi (Swagger UI)** | 수기 문서 | 자동화 + API 탐색 편의 |
| 테스트 | **JUnit 5 + Testcontainers(Postgres) + AssertJ** | H2 모킹 | 운영 DB와 동일 엔진에서 검증, 동시성 테스트 신뢰성 |
| 프런트 | **React 19 + Vite + TypeScript** | CRA, Next.js | 가볍고 빠름. SPA 대시보드엔 Next는 과함 |
| 서버상태 | **TanStack Query v5** | Redux | 캐싱/SWR·로딩·에러 상태 표준화 |
| 차트 | **Recharts** | visx, Chart.js | 선언적, 대시보드 빠른 구축 |
| 스타일 | **Tailwind CSS + 소수 자작 컴포넌트** | MUI | 템플릿틱 회피·경량. 디자인 토큰으로 의도적 위계 |
| 컨테이너 | **Docker + docker compose** | 로컬 직접 설치 | *한 번에 로컬 재현* |

---

## 2. 로컬 실행 전략 — Docker 우선 (목표: 로컬 실행/테스트 가능)

### 2.1 한 방 실행 (기본 경로)
```bash
cp .env.example .env        # 비밀값은 환경변수로만
docker compose up --build   # postgres + backend + frontend 동시 기동
# → 프론트 http://localhost:3000, API http://localhost:8080, Swagger /swagger-ui
```
- `db`(postgres:16) → `backend`(멀티스테이지 JRE21 이미지) → `frontend`(nginx 정적 서빙 + `/api` 리버스 프록시).
- `depends_on` + **healthcheck**로 DB 준비 후 백엔드 기동. Flyway가 부팅 시 마이그레이션 + seed 적용.
- 시드: 기본 `ADMIN` 계정, 주요 모델 가격(`ModelPrice`), 데모 사용량 이벤트.

### 2.2 개발 모드 (핫리로드, 보조 경로)
```bash
docker compose up db                 # DB만 컨테이너로
./gradlew bootRun                    # 백엔드 핫리로드
cd frontend && npm run dev           # Vite HMR
```

### 2.3 컨테이너 구성
| 서비스 | 이미지/빌드 | 포트 | 비고 |
|---|---|---|---|
| db | postgres:16 | 5432 | named volume 영속, healthcheck |
| backend | `backend/Dockerfile` (gradle build → eclipse-temurin:21-jre) | 8080 | Flyway 자동 마이그레이션 |
| frontend | `frontend/Dockerfile` (node build → nginx) | 3000 | nginx가 `/api` → backend 프록시 |

> 비밀값(JWT secret, DB 패스워드)은 `.env`로만 주입, 레포에는 `.env.example`만 커밋.

---

## 3. 아키텍처 개요 & 요청 흐름 (설계문서 §3 시드)

```mermaid
flowchart LR
  client[수집 클라이언트] -- POST /usage-events (API key) --> be
  browser[React 대시보드] -- JWT --> be
  subgraph be[Spring Boot]
    ctrl[Controller] --> svc[Service]
    svc --> price[비용산정<br/>ModelPrice]
    svc --> budget[예산평가<br/>정확히-1회 알림]
    svc --> repo[(JPA Repository)]
  end
  repo --> db[(PostgreSQL)]
```

**수집 요청 흐름**: `POST /usage-events` → eventId 멱등 체크 → 가격 카탈로그로 비용 산정 → UsageEvent 저장 → BudgetUsage 원자적 누적 → 임계 초과 시 Alert(유니크) 생성 → 201(신규)/200(중복).

---

## 4. 디렉토리 구조 (모노레포)

```
llm-cost-tracker/
├── docker-compose.yml
├── .env.example
├── docs/            PRD.md · PLAN.md · DESIGN.md(최종, 설계문서 7항목)
├── backend/
│   ├── Dockerfile
│   ├── build.gradle.kts
│   └── src/main/java/.../  (feature 패키지: usage, pricing, budget, alert, auth, common)
│       src/main/resources/db/migration/
│         V1__baseline.sql · V2__domain.sql · V3__seed_model_prices.sql
│         V4__usage_attribution.sql · V5__usage_daily_rollup.sql · V6__cost_anomaly.sql
│       src/test/java/...   (단위·통합·동시성 테스트)
└── frontend/
    ├── Dockerfile · nginx.conf
    └── src/{components,hooks,lib,api,pages}/  (feature 단위 구성)
```
> 코딩 규칙: 한국어 주석 / 영문 식별자, 파일당 ≤800줄·함수 ≤50줄, feature 단위 폴더, 불변 지향.

---

## 5. 구현 단계 (Phases · 각 DoD)

| Phase | 내용 | DoD |
|---|---|---|
| **P0 부트스트랩** | 모노레포, docker compose(db+backend+frontend), Dockerfile, Flyway 베이스라인 | `docker compose up`으로 빈 백엔드 헬스체크 + 프론트 페이지 노출 |
| **P1 도메인/스키마** | 엔티티 5종 + Flyway V1 + 인덱스 + seed | 마이그레이션 적용, `ddl-auto=validate` 통과 |
| **P2 수집 API(F1·F2)** | `POST /usage-events` 멱등 + 서버측 비용산정 | 멱등 재전송 통합테스트(1건·비용 1회) 통과 |
| **P3 집계 조회(F3)** | `GET /usage` 기간·그룹·TZ + 인덱스 + 페이지네이션 | EXPLAIN으로 인덱스 사용 확인, 응답 검증 |
| **P4 예산·알림(F4·F5)** | budgets CRUD + 원자적 누적 + 정확히-1회 알림 | **동시성 테스트**(N스레드→알림 1회) 통과 |
| **P5 인증(F7)** | Spring Security + JWT, ADMIN/VIEWER, API 키 분리 | 권한별 접근 테스트, seed admin 로그인 |
| **P6 대시보드(F6)** | 개요·라인·도넛·예산 게이지·알림. TanStack Query+Recharts | ✓ 실 API 연동, 로그인(JWT)·역할 게이트, 320~1440 반응형 |
| **P7 문서 마감** | DESIGN.md(7항목), ERD, 구성도, 요청흐름, API예시, EXPLAIN, AI 도구활용(§6), README | 설계문서 7항목 체크리스트 완료 |
| **P8 분석 확장** | ④ 키/유저 귀속(V4) · ③ 일별 롤업(V5) · ① 예산 예측 · ② 이상 탐지(V6) + 프론트 섹션 4종 | 통합·단위 테스트(120개) green, 라이브 DB 검증 완료 (2026-06-25) |

**MVP 컷라인**: 당초 P0~P4 + P6(최소)가 목표였으나 P5(인증)·P6(대시보드)·P7(문서)·Testcontainers까지 전 항목 구현 완료. 이후 P8(분석 확장 4종)도 추가 구현하여 최종 제출 범위에 포함.

---

## 6. 테스트 전략 (설계문서 보강)

- 단위: 비용 산정(경계·미가격), 예산 임계 평가, `BudgetForecastCalculator` 순수 함수, `AnomalyDetector` z-score 경계.
- 통합(Testcontainers Postgres): 수집 멱등, 집계 정확성, 권한, **귀속 groupBy**, **롤업 멱등성**, **예측 상태 전환**, **이상 탐지 스코프**.
- 동시성: 예산 임계 동시 초과 → 알림 정확히-1회(ExecutorService + CountDownLatch).
- 목표: 핵심 경로 우선, 커버리지보다 **행동 검증** 중시. 총 120개 통합·단위 테스트 green(외부 PG 기준, `./gradlew test` 실행 검증) + 프론트 Vitest 31개.

### Test DB 격리

통합 테스트는 전용 격리 DB(`tokenledger_test`)에서만 실행한다. 테스트가 `deleteAll`을 호출하므로 라이브 `tokenledger` DB에 연결하면 데모 데이터가 삭제된다.

| 모드 | 동작 |
| --- | --- |
| `TEST_DATASOURCE_URL` 환경변수 지정 | 지정된 외부 Postgres URL 사용 (Docker-in-Gradle 등) |
| 환경변수 미설정 (기본) | Testcontainers가 `tokenledger_test` DB를 자동 기동 |

---

## 7. AI 도구 활용 기록 (→ DESIGN.md §6)

- **DESIGN.md §6 (AI 도구 활용 내역)** 에 기록: ① 어떤 도구를(Claude Code, Context7) 어떤 목적으로 ② AI 생성 코드 중 **직접 수정한 부분과 이유**(비용 DECIMAL 정밀도, 동시성 원자연산, 시간대 버킷팅 등).

---

## 8. 다음 액션

1. PRD/PLAN 사용자 리뷰 → 확정.
2. **P0 스캐폴드**: docker compose + 백엔드/프론트 골격 생성 후 `docker compose up` 기동 검증.
3. 이후 P1~ 순차 진행(각 Phase TDD).
