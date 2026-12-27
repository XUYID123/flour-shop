import { ElMessage } from 'element-plus'
import { ApiError, type ApiResult, type AuthTokens } from '@/types/api'
import { clearTokens, getAccessToken, getRefreshToken, saveTokens } from '@/utils/storage'
import { createTraceId } from '@/utils/format'

const rawBase = (import.meta.env.VITE_API_BASE_URL || '/').trim()
const BASE_URL = rawBase === '/' ? '' : rawBase.replace(/\/+$/, '')

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  params?: Record<string, string | number | boolean | undefined | null>
  body?: unknown
  headers?: Record<string, string>
  auth?: boolean
  skipRefresh?: boolean
  silent?: boolean
}

function buildUrl(path: string, params?: RequestOptions['params']): string {
  const normalized = path.startsWith('/') ? path : `/${path}`
  const base = `${BASE_URL}${normalized}`
  if (!params) {
    return base
  }
  const qs = Object.entries(params)
    .filter(([, v]) => v !== undefined && v !== null && String(v) !== '')
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`)
    .join('&')
  return qs ? `${base}?${qs}` : base
}

let refreshPromise: Promise<boolean> | null = null

async function tryRefresh(): Promise<boolean> {
  const rt = getRefreshToken()
  if (!rt) {
    clearTokens()
    return false
  }
  if (!refreshPromise) {
    refreshPromise = fetch(buildUrl('/api/auth/refresh'), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Trace-Id': createTraceId()
      },
      body: JSON.stringify({ refreshToken: rt })
    })
      .then(async (res) => {
        const payload = (await res.json().catch(() => null)) as ApiResult<AuthTokens> | null
        if (res.ok && payload?.code === 'OK' && payload.data) {
          saveTokens(payload.data.accessToken, payload.data.refreshToken)
          return true
        }
        clearTokens()
        return false
      })
      .catch(() => false)
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method || 'GET'
  const shouldAuth = options.auth !== false
  const traceId = createTraceId()

  const headers: Record<string, string> = {
    'X-Trace-Id': traceId,
    ...(options.headers || {})
  }
  if (options.body !== undefined && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json'
  }
  if (shouldAuth) {
    const token = getAccessToken()
    if (token) {
      headers.Authorization = `Bearer ${token}`
    }
  }

  let res: Response
  try {
    res = await fetch(buildUrl(path, options.params), {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body)
    })
  } catch {
    const err = new ApiError(0, 'NETWORK_ERROR', '网络异常，请检查后端服务是否已启动', traceId)
    if (!options.silent) ElMessage.error(err.message)
    throw err
  }

  const payload = (await res.json().catch(() => null)) as ApiResult<T> | null
  if (res.ok && payload?.code === 'OK') {
    return payload.data
  }

  const code = payload?.code || `HTTP_${res.status}`
  const message = payload?.message || `请求失败（HTTP ${res.status}）`
  const respTrace = payload?.traceId || traceId

  if (
    res.status === 401 &&
    shouldAuth &&
    !options.skipRefresh &&
    (code === 'ACCESS_TOKEN_EXPIRED' || code === 'INVALID_ACCESS_TOKEN')
  ) {
    const ok = await tryRefresh()
    if (ok) {
      return request<T>(path, { ...options, skipRefresh: true })
    }
  }

  const err = new ApiError(res.status, code, message, respTrace)
  if (!options.silent) {
    ElMessage.error(res.status === 403 ? `无操作权限：${message}` : message)
  }
  throw err
}
