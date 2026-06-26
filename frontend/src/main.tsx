import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'

// 애플리케이션 진입점 — React 19 StrictMode
const rootElement = document.getElementById('root')
if (!rootElement) {
  throw new Error('Root element #root 를 찾을 수 없습니다.')
}

createRoot(rootElement).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
