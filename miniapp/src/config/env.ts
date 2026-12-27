/**
 * 运行时环境配置：API 基础地址来自 VITE_API_BASE_URL，默认指向本地后端。
 */
const DEFAULT_BASE_URL = 'http://127.0.0.1:8080'
const DEFAULT_TIMEOUT_MS = 10000

const rawBaseUrl = (import.meta.env.VITE_API_BASE_URL || DEFAULT_BASE_URL).trim()
const rawTimeout = Number(import.meta.env.VITE_API_TIMEOUT_MS)

// 支持 VITE_API_BASE_URL=/ 走同源 Vite /api 代理（方便内网穿透单域名手机访问）
export const API_BASE_URL = rawBaseUrl === '/' ? '' : rawBaseUrl.replace(/\/+$/, '')
export const API_TIMEOUT_MS =
  Number.isFinite(rawTimeout) && rawTimeout >= 1000 ? rawTimeout : DEFAULT_TIMEOUT_MS
