#!/usr/bin/env bash
# ──────────────────────────────────────────────────────────────────────────────
# seed-demo.sh — TokenLedger 데모 데이터 재현 가능(idempotent) 시드 스크립트
#
# 목적: 통합테스트가 비운 데모 데이터를 풍부하게 복원한다. 여러 번 돌려도 안전하다
#       (eventId/email/key_hash/예산조합 기준으로 존재 시 skip).
#
# 동작 대상: 실행 중인 `tokenledger` DB + ROOT 에서 서빙되는 API(http://localhost:8080).
#            `tokenledger_test` 는 절대 건드리지 않는다. gradle/maven/테스트도 실행하지 않는다.
#
# 시드 구성:
#   1) model_price — model_price 가 비어 있을 때만 V3 단가 행을 replay (Flyway V3 는 재실행 안 됨)
#   2) users + keys — psql 멱등 upsert. alice(2키)/bob(1키) + 기존 seed 키 재사용으로
#                     user→key 계층(alice 가 키 2개로 서로 다른 비용)을 보여준다
#   3) usage events — POST /usage-events 로 ~90일치(2026-03-27..2026-06-25) 현실적 분포 생성
#                     (4모델 × 3프로젝트+untagged × 4키, 스파이크 포함, eventId 멱등)
#   4) budgets — admin API 로 DAILY/WEEKLY/MONTHLY/YEARLY(GLOBAL+PROJECT) 생성, 409 graceful skip
#   5) rollup — usage_daily_rollup 을 ADMIN 트리거(POST /usage/rollup/recompute)로 즉시 채운다
#               (정상 경로는 매일 03:00 KST cron + 앱 기동 시 runner; 시드 직후엔 수동 트리거가 확실)
#
# 사용법:  cd /Users/mideum/projects/llm-cost-tracker && bash scripts/seed-demo.sh
# ──────────────────────────────────────────────────────────────────────────────
set -euo pipefail

# ── 설정 ──────────────────────────────────────────────────────────────────────
BASE_URL="${BASE_URL:-http://localhost:8080}"
PROJECT_DIR="${PROJECT_DIR:-/Users/mideum/projects/llm-cost-tracker}"
ADMIN_EMAIL="admin@tokenledger.local"
ADMIN_PASSWORD="adminpass123"

# 데모 raw API 키 원문(스크립트 내 변수로 보관). key_hash = lowercase_hex(SHA-256(raw)).
ALICE_PROD_RAW="demo-alice-prod-key-2f7c91a4e8"
ALICE_CI_RAW="demo-alice-ci-key-6b1d80f3c2"
BOB_DEFAULT_RAW="demo-bob-default-key-9a4e27d5b1"
SEED_RAW="local-dev-api-key-seed-value-for-testing"   # 기존 default-seed-key (admin 소유)

cd "$PROJECT_DIR"

# psql 헬퍼 — 실행 중 tokenledger DB 에 대해서만 동작
psql_run() { docker compose exec -T db psql -U tokenledger -d tokenledger -v ON_ERROR_STOP=1 "$@"; }
sha256_hex() { printf %s "$1" | shasum -a 256 | cut -d' ' -f1; }

echo "════════════════════════════════════════════════════════════════"
echo " TokenLedger 데모 시드 시작 — DB=tokenledger  API=$BASE_URL"
echo "════════════════════════════════════════════════════════════════"

# ── 1) model_price: 비어 있을 때만 V3 단가 replay ──────────────────────────────
echo ""
echo "▶ [1/5] model_price 시드 (비어 있을 때만 V3 replay)"
MP_COUNT=$(psql_run -tAc "SELECT count(*) FROM model_price")
if [ "$MP_COUNT" -eq 0 ]; then
  psql_run <<'SQL'
INSERT INTO model_price (provider, model, input_price_per_1k, output_price_per_1k, currency, effective_from)
VALUES
    ('openai',    'gpt-4o',                       0.002500, 0.010000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-4o-mini',                  0.000150, 0.000600, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-4-turbo',                  0.010000, 0.030000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-3.5-turbo',                0.000500, 0.001500, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-5-sonnet-20241022',   0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-7-sonnet-20250219',   0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-sonnet-4-20250514',     0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-5-haiku-20241022',    0.000800, 0.004000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-opus-20240229',       0.015000, 0.075000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-haiku-20240307',      0.000250, 0.001250, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00')
ON CONFLICT (provider, model, effective_from) DO NOTHING;
SQL
  echo "  → model_price 비어 있어 V3 10행 삽입 완료"
else
  echo "  → model_price 이미 $MP_COUNT 행 존재 → skip (idempotent)"
fi

# ── 2) 데모 사용자 + API 키 (멱등 upsert) ──────────────────────────────────────
# password_hash 는 기존 admin 행에서 복사(bcrypt). 데모 VIEWER 는 로그인 용도가 아니라
# user→key 귀속 계층 시연 목적이므로 임의 로그인 비번이 필요 없다.
echo ""
echo "▶ [2/5] 데모 사용자 + API 키 시드 (멱등 upsert)"

# bcrypt 해시 1개를 admin 에서 빌려 데모 VIEWER 들의 password_hash 자리에 둔다(빈값 NOT NULL 회피).
BORROW_HASH=$(psql_run -tAc "SELECT password_hash FROM app_user WHERE email='${ADMIN_EMAIL}'")

ensure_user() { # $1=email $2=role  → user id 반환(stdout)
  local email="$1" role="$2"
  psql_run -tAc "INSERT INTO app_user(email, password_hash, role) VALUES ('${email}', '${BORROW_HASH}', '${role}') ON CONFLICT (email) DO NOTHING;" >/dev/null
  psql_run -tAc "SELECT id FROM app_user WHERE email='${email}'"
}

ensure_key() { # $1=user_id $2=label $3=raw  → key_hash
  local uid="$1" label="$2" raw="$3" hash
  hash=$(sha256_hex "$raw")
  # key_hash UNIQUE → 존재 시 skip. active=true 보장.
  psql_run -tAc "INSERT INTO api_key(user_id, label, key_hash, active) VALUES (${uid}, '${label}', '${hash}', TRUE) ON CONFLICT (key_hash) DO NOTHING;" >/dev/null
}

ALICE_ID=$(ensure_user "demo-alice@tokenledger.local" "VIEWER" | tr -d '[:space:]')
BOB_ID=$(ensure_user   "demo-bob@tokenledger.local"   "VIEWER" | tr -d '[:space:]')
ensure_key "$ALICE_ID" "alice-prod"  "$ALICE_PROD_RAW"
ensure_key "$ALICE_ID" "alice-ci"    "$ALICE_CI_RAW"
ensure_key "$BOB_ID"   "bob-default" "$BOB_DEFAULT_RAW"
echo "  → demo-alice(id=$ALICE_ID): alice-prod, alice-ci  /  demo-bob(id=$BOB_ID): bob-default  + 기존 default-seed-key 재사용"

# ── 3) 사용량 이벤트 생성 (POST /usage-events, 키별 X-Api-Key) ──────────────────
echo ""
echo "▶ [3/5] 사용량 이벤트 생성 (~90일, 멱등 eventId)"

# 키 라우팅: 라벨 → (raw key, 사용 모델군, 사용 프로젝트군). 키마다 다른 모델/프로젝트/볼륨으로
# per-user / per-key 가 의미있게 달라지도록(특히 alice 의 두 키가 비용이 다르도록) 설계.
#   alice-prod  → 고가 모델(opus/gpt-4o) · web-app/mobile      · 높은 볼륨  → 비용 큼
#   alice-ci    → 저가 모델(haiku/gpt-4o-mini) · batch-pipeline · 낮은 볼륨  → 비용 작음
#   bob-default → 중간(sonnet/gpt-4o-mini) · web-app/untagged
#   seed key    → 잡다(gpt-3.5/3-5-sonnet) · 전 프로젝트 + untagged
post_event() { # $1=raw_key $2=eventId $3=provider $4=model $5=in $6=out $7=projectTagOrEmpty $8=occurredAt
  local body
  if [ -n "$7" ]; then
    body=$(printf '{"eventId":"%s","provider":"%s","model":"%s","inputTokens":%s,"outputTokens":%s,"projectTag":"%s","occurredAt":"%s"}' "$2" "$3" "$4" "$5" "$6" "$7" "$8")
  else
    body=$(printf '{"eventId":"%s","provider":"%s","model":"%s","inputTokens":%s,"outputTokens":%s,"occurredAt":"%s"}' "$2" "$3" "$4" "$5" "$6" "$8")
  fi
  # 201=신규, 200=멱등 중복(재실행 안전). 둘 다 성공으로 본다.
  curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE_URL/usage-events" \
    -H 'Content-Type: application/json' -H "X-Api-Key: $1" -d "$body"
}

# 결정론적 의사난수(재실행 시 동일 분포) — eventId 도 결정론적이라 두 번째 실행은 전부 200.
rng_state=12345
rng() { rng_state=$(( (rng_state * 1103515245 + 12345) & 0x7fffffff )); echo $(( rng_state % $1 )); }

created=0; duplicated=0; total=0
START_EPOCH=$(date -j -f "%Y-%m-%d" "2026-03-27" +%s 2>/dev/null || date -d "2026-03-27" +%s)
DAYS=90

emit_for_key() { # $1=label $2=raw $3=provider1 $4=model1 $5=provider2 $6=model2 $7=projCSV $8=baseEventsPerDay $9=tokenScale
  local label="$1" raw="$2" p1="$3" m1="$4" p2="$5" m2="$6" projCSV="$7" base="$8" scale="$9"
  IFS=',' read -r -a projs <<< "$projCSV"
  local d
  for ((d=0; d<DAYS; d++)); do
    # 하루 걸러 발생시켜 총량을 200~400 목표 범위로 유지하되 ~90일 스팬은 유지한다.
    if (( d % 2 == 1 )); then continue; fi
    local epoch occurred n i
    epoch=$(( START_EPOCH + d*86400 + 9*3600 ))   # 발생일 약 09:00Z 부근에서 시작
    # 일별 이벤트 수: base ± 변동, 그리고 매 13일째 스파이크(이상탐지/예산초과 신호용)
    n=$(( base + $(rng 2) ))
    if (( d % 13 == 0 )); then n=$(( n + base*4 )); fi   # 스파이크 데이
    for ((i=0; i<n; i++)); do
      occurred=$(date -u -j -f "%s" "$(( epoch + i*137 ))" "+%Y-%m-%dT%H:%M:%SZ" 2>/dev/null || date -u -d "@$(( epoch + i*137 ))" "+%Y-%m-%dT%H:%M:%SZ")
      # 모델 2개 중 택1, 프로젝트군 중 택1(일부는 untagged)
      local provider model proj
      if (( $(rng 2) == 0 )); then provider="$p1"; model="$m1"; else provider="$p2"; model="$m2"; fi
      local pi=$(( $(rng ${#projs[@]}) ))
      proj="${projs[$pi]}"
      [ "$proj" = "untagged" ] && proj=""
      # 토큰: 수백~수만, scale 로 키별 볼륨 차등
      local in out
      in=$(( (500 + $(rng 12000)) * scale / 10 ))
      out=$(( (200 + $(rng 6000)) * scale / 10 ))
      local eid="demo-${label}-${d}-${i}"
      local code
      code=$(post_event "$raw" "$eid" "$provider" "$model" "$in" "$out" "$proj" "$occurred")
      total=$(( total + 1 ))
      if [ "$code" = "201" ]; then created=$(( created + 1 ))
      elif [ "$code" = "200" ]; then duplicated=$(( duplicated + 1 ))
      else echo "  ! 예상외 응답 $code (eid=$eid)"; fi
    done
  done
}

# alice-prod: 고가 모델·높은 볼륨 (scale 18)
emit_for_key "alice-prod"  "$ALICE_PROD_RAW"  "anthropic" "claude-3-opus-20240229" "openai" "gpt-4o" "web-app,mobile" 1 18
# alice-ci: 저가 모델·낮은 볼륨 (scale 6) — alice-prod 와 명확히 다른 비용
emit_for_key "alice-ci"    "$ALICE_CI_RAW"    "anthropic" "claude-3-haiku-20240307" "openai" "gpt-4o-mini" "batch-pipeline" 1 6
# bob-default: 중간 모델·중간 볼륨 (scale 10)
emit_for_key "bob-default" "$BOB_DEFAULT_RAW" "anthropic" "claude-3-5-sonnet-20241022" "openai" "gpt-4o-mini" "web-app,untagged" 1 10
# seed key: 잡다 모델·전 프로젝트+untagged (scale 8)
emit_for_key "seed"        "$SEED_RAW"        "openai" "gpt-3.5-turbo" "anthropic" "claude-3-5-haiku-20241022" "web-app,batch-pipeline,mobile,untagged" 1 8

# untagged 전용 소량 배치 — projectTag 를 명시적으로 비워 'untagged' 드릴다운 차원에 확실히 신호를 남긴다.
# (위 키별 분포의 의사난수가 untagged 버킷을 자주 비켜가므로 별도 보강)
emit_untagged() { # seed 키로 ~7일 간격 untagged 이벤트 생성
  local d epoch occurred eid code in out
  for ((d=0; d<DAYS; d+=7)); do
    epoch=$(( START_EPOCH + d*86400 + 12*3600 ))
    occurred=$(date -u -j -f "%s" "$epoch" "+%Y-%m-%dT%H:%M:%SZ" 2>/dev/null || date -u -d "@$epoch" "+%Y-%m-%dT%H:%M:%SZ")
    in=$(( 1000 + $(rng 8000) )); out=$(( 500 + $(rng 4000) ))
    eid="demo-untagged-${d}"
    code=$(post_event "$SEED_RAW" "$eid" "openai" "gpt-4o-mini" "$in" "$out" "" "$occurred")
    total=$(( total + 1 ))
    if [ "$code" = "201" ]; then created=$(( created + 1 ))
    elif [ "$code" = "200" ]; then duplicated=$(( duplicated + 1 ))
    else echo "  ! 예상외 응답 $code (eid=$eid)"; fi
  done
}
emit_untagged

echo "  → 이벤트 시도 ${total}건  (신규 201=${created}, 멱등중복 200=${duplicated})"

# ── 4) 예산 생성 (admin API, 모든 주기 + GLOBAL/PROJECT 혼합, 409 skip) ─────────
echo ""
echo "▶ [4/5] 예산 생성 (DAILY/WEEKLY/MONTHLY/YEARLY, GLOBAL+PROJECT)"
TOKEN=$(curl -s -X POST "$BASE_URL/auth/login" -H 'Content-Type: application/json' \
  -d "{\"email\":\"${ADMIN_EMAIL}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')

# 활성 예산을 (scope, projectTag, period) 기준으로 멱등 보장하고, 한도를 항상 목표값으로 enforce 한다.
# - 신규: POST 로 생성
# - 이미 존재(409): 활성 예산 id 를 조회해 PATCH 로 limit 을 목표값으로 맞춘다(재실행 시 한도 정합).
#   (active 예산은 (scope, COALESCE(project_tag,''), period) 당 1개라 조회가 유일하다)
upsert_budget() { # $1=scope $2=projectTagOrEmpty $3=period $4=limitAmount
  local scope="$1" proj="$2" period="$3" limit="$4" body code
  if [ -n "$proj" ]; then
    body=$(printf '{"scope":"%s","projectTag":"%s","period":"%s","limitAmount":%s}' "$scope" "$proj" "$period" "$limit")
  else
    body=$(printf '{"scope":"%s","period":"%s","limitAmount":%s}' "$scope" "$period" "$limit")
  fi
  code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE_URL/budgets" \
    -H 'Content-Type: application/json' -H "Authorization: Bearer $TOKEN" -d "$body")
  if [ "$code" = "201" ]; then
    echo "  → 생성: scope=$scope proj='${proj}' period=$period limit=$limit (201)"
  elif [ "$code" = "409" ]; then
    # 활성 예산 id 조회 후 PATCH 로 한도 enforce (재실행 정합성)
    local bid
    bid=$(psql_run -tAc "SELECT id FROM budget WHERE active=TRUE AND scope='${scope}' AND COALESCE(project_tag,'')='${proj}' AND period='${period}' LIMIT 1" | tr -d '[:space:]')
    if [ -n "$bid" ]; then
      curl -s -o /dev/null -X PATCH "$BASE_URL/budgets/${bid}" \
        -H 'Content-Type: application/json' -H "Authorization: Bearer $TOKEN" \
        -d "$(printf '{"limitAmount":%s}' "$limit")"
      echo "  → 존재(409) → id=$bid 한도 PATCH limit=$limit (idempotent enforce)"
    else
      echo "  → 존재(409)지만 id 조회 실패: scope=$scope proj='${proj}' period=$period"
    fi
  else
    echo "  ! 예상외 응답 $code: scope=$scope proj='${proj}' period=$period"
  fi
}

# 한도는 현재 기간(2026-06) 실제 spend 대비 일부가 near/over 가 되도록 의도적으로 타이트하게 설정한다.
# (forecast 는 현재 기간 누적을 기간 종료까지 선형 투영 → MONTHLY 한도를 월 누적치 근처로 두면 AT_RISK/OVER 가 뜬다.)
# 6월 누적: 글로벌 ~$14, web-app ~$14, batch ~$0.07. 따라서:
# 아래 한도는 4b 의 현재-기간 누적(오늘 web-app ~$7.9)이 만드는 budget_usage 버킷 기준으로
# 의도된 status 가 나오도록 보정한 값이다(과거 이벤트는 예산보다 먼저 수집돼 누적 안 됨):
#   DAILY/WEEKLY(GLOBAL) = OVER, MONTHLY(GLOBAL) = AT_RISK, MONTHLY(web-app) = OVER, YEARLY/batch = ON_TRACK
upsert_budget "GLOBAL"  ""               "DAILY"   1       # 오늘 누적 ~$7.9 ≫ $1 → OVER (WARN+CRITICAL 알림)
upsert_budget "GLOBAL"  ""               "WEEKLY"  5       # 이번주 누적 ~$8.8 > $5 → OVER (WARN+CRITICAL 알림)
upsert_budget "GLOBAL"  ""               "MONTHLY" 9       # 6월 누적(현재기간) ~$7.9, $9 → ~88% 투영 초과 → AT_RISK
upsert_budget "GLOBAL"  ""               "YEARLY"  100     # 연 누적 대비 여유 → ON_TRACK
upsert_budget "PROJECT" "web-app"        "MONTHLY" 6       # web-app 6월 누적 ~$7.9 > $6 → OVER
upsert_budget "PROJECT" "batch-pipeline" "WEEKLY"  5       # batch 주간 소액 → ON_TRACK (정상 대조군)

# ── 4b) 현재 기간 누적 트래픽 (예산 생성 후 → 실제 ingest 경로로 budget_usage 누적·알림 발화) ──
# forecast/alert 는 budget_usage(현재 기간 버킷)를 읽는다. 과거 이벤트는 예산보다 먼저 수집돼
# 누적되지 않았으므로, 예산 생성 직후 '오늘' 날짜의 priced 이벤트를 소량 흘려보내
# 진짜 accumulate→alert 경로를 태운다. eventId 는 결정론적 → 재실행 시 200(중복, 이중계상 없음).
echo ""
echo "▶ [4b/5] 현재 기간 누적 트래픽 (web-app, 오늘 날짜 → MONTHLY/DAILY 한도 초과 유도)"
NOW_ISO=$(date -u "+%Y-%m-%dT%H:%M:%SZ")
acc_created=0; acc_dup=0
# web-app 고가(opus) 이벤트 5건 — GLOBAL(DAILY/WEEKLY/MONTHLY/YEARLY) + web-app(MONTHLY) 예산에 누적.
# 6월 MTD(~$14)에 더해 $15 MONTHLY 한도를 넘기고, $1 DAILY 한도는 즉시 초과 → OVER/알림.
for n in 1 2 3 4 5; do
  code=$(post_event "$ALICE_PROD_RAW" "demo-current-webapp-${n}" "anthropic" "claude-3-opus-20240229" 30000 15000 "web-app" "$NOW_ISO")
  if [ "$code" = "201" ]; then acc_created=$(( acc_created + 1 )); elif [ "$code" = "200" ]; then acc_dup=$(( acc_dup + 1 )); fi
done
# batch-pipeline 저가(haiku) 이벤트 1건 — 대조군: WEEKLY $5 한도 대비 소액 → ON_TRACK 유지.
code=$(post_event "$ALICE_CI_RAW" "demo-current-batch-1" "anthropic" "claude-3-haiku-20240307" 2000 1000 "batch-pipeline" "$NOW_ISO")
if [ "$code" = "201" ]; then acc_created=$(( acc_created + 1 )); elif [ "$code" = "200" ]; then acc_dup=$(( acc_dup + 1 )); fi
echo "  → 누적 트래픽 6건 (신규 201=${acc_created}, 멱등중복 200=${acc_dup})"

# ── 5) rollup 채우기 (ADMIN 수동 트리거) ────────────────────────────────────────
echo ""
echo "▶ [5/5] usage_daily_rollup 재계산 트리거 (POST /usage/rollup/recompute)"
# 정상 운영 경로: 매일 03:00 KST cron(UsageRollupScheduler) + 앱 기동 시 UsageRollupStartupRunner.
# 시드 직후에는 다음 cron 까지 기다리지 않도록 ADMIN 엔드포인트로 즉시 전체 재계산한다(멱등: DELETE+INSERT...SELECT).
ROLLUP_RESP=$(curl -s -X POST "$BASE_URL/usage/rollup/recompute" -H "Authorization: Bearer $TOKEN")
echo "  → rollup 응답: $ROLLUP_RESP"

# ── 검증 + 결과 출력 ────────────────────────────────────────────────────────────
echo ""
echo "════════════════════════════════════════════════════════════════"
echo " 시드 후 행 수 검증"
echo "════════════════════════════════════════════════════════════════"
psql_run -c "SELECT 'usage_event' t, count(*) FROM usage_event
       UNION ALL SELECT 'usage_daily_rollup', count(*) FROM usage_daily_rollup
       UNION ALL SELECT 'model_price', count(*) FROM model_price
       UNION ALL SELECT 'budget', count(*) FROM budget
       UNION ALL SELECT 'api_key', count(*) FROM api_key
       UNION ALL SELECT 'app_user', count(*) FROM app_user
       UNION ALL SELECT 'alert', count(*) FROM alert
       ORDER BY t;"

echo ""
echo "── GET /usage (groupBy=week) NON-empty 증명 (첫 400자) ──"
WEEK=$(curl -s "$BASE_URL/usage?from=2026-03-01T00:00:00%2B09:00&to=2026-06-30T23:59:59%2B09:00&groupBy=week&tz=Asia/Seoul" -H "Authorization: Bearer $TOKEN")
echo "${WEEK:0:400}"

echo ""
echo "── GET /usage (groupBy=user,apiKey) — alice 2키 증명 (첫 600자) ──"
UK=$(curl -s "$BASE_URL/usage?from=2026-03-01T00:00:00%2B09:00&to=2026-06-30T23:59:59%2B09:00&groupBy=user,apiKey&tz=Asia/Seoul" -H "Authorization: Bearer $TOKEN")
echo "${UK:0:600}"

echo ""
echo "── GET /budgets/forecast — 예산 소진 예측 상태(일부 AT_RISK/OVER 기대) ──"
curl -s "$BASE_URL/budgets/forecast" -H "Authorization: Bearer $TOKEN" \
  | python3 -c 'import sys,json
for f in json.load(sys.stdin):
    print("  scope=%-7s period=%-7s proj=%-14s status=%s" % (
        f.get("scope"), f.get("period"), str(f.get("projectTag")), f.get("status")))' 2>/dev/null \
  || echo "  (forecast 파싱 실패 — 원시 응답 확인 필요)"

echo ""
echo "── 발화된 alert (예산 임계 초과 — WARN/CRITICAL) ──"
psql_run -c "SELECT a.budget_id, b.scope, b.period, COALESCE(b.project_tag,'(global)') proj, a.level
       FROM alert a JOIN budget b ON b.id=a.budget_id
       ORDER BY a.budget_id, a.level;"

echo ""
echo "════════════════════════════════════════════════════════════════"
echo " 시드 완료 요약"
echo "  · model_price: V3 단가(empty 일 때만 replay)"
echo "  · 사용자/키: demo-alice(alice-prod, alice-ci) + demo-bob(bob-default) + 기존 default-seed-key"
echo "  · 이벤트: ~90일(2026-03-27..06-25), 4모델·3프로젝트+untagged·4키, 스파이크 포함, eventId 멱등"
echo "  · 예산: DAILY/WEEKLY/MONTHLY/YEARLY(GLOBAL) + web-app(MONTHLY)/batch-pipeline(WEEKLY) PROJECT"
echo "  · rollup: ADMIN 트리거로 즉시 채움(평시엔 03:00 KST cron + 기동 runner)"
echo "════════════════════════════════════════════════════════════════"
