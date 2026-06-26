# =============================================
# 멀티스테이지 빌드 — TokenLedger 프론트엔드
# Stage 1: Node.js 로 React + Vite 빌드
# Stage 2: nginx 로 정적 파일 서빙 + /api 프록시
# =============================================

# ── Stage 1: 빌드 ────────────────────────────
FROM node:22-alpine AS builder

WORKDIR /app

# 의존성 캐시 최적화: package.json 먼저 복사
COPY package.json ./
RUN npm install

# 소스 복사 후 프로덕션 빌드
COPY . .
RUN npm run build

# ── Stage 2: nginx 런타임 ────────────────────
FROM nginx:alpine

# 빌드 산출물 복사
COPY --from=builder /app/dist /usr/share/nginx/html

# nginx 설정 복사 (SPA 라우팅 + /api 프록시)
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
