import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

// Vite 설정 — React + Tailwind CSS v4 (Vite 플러그인 방식)
export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
  ],
  test: {
    // jsdom 환경에서 React 컴포넌트·브라우저 API 테스트
    environment: 'jsdom',
    // describe/it/expect 를 import 없이 전역으로 사용
    globals: true,
    // jest-dom 커스텀 matcher 등록
    setupFiles: ['./src/test/setup.ts'],
  },
  server: {
    port: 5173,
    // 개발 모드: /api 요청을 백엔드로 프록시
    // 백엔드에는 /api prefix 가 없으므로 제거한다 (prod nginx 의 proxy_pass .../ 와 동일 동작).
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, ''),
      },
    },
  },
})
