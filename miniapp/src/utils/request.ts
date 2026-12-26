import { API_BASE_URL, API_TIMEOUT_MS } from '@/config/env'
import { ApiError, type ApiResult, type AuthTokens } from '@/types/api'
import {
  clearAuthSession,
  getAccessToken,
  getRefreshToken,
  saveAuthSession
} from '@/utils/storage'
import { createTraceId } from '@/utils/trace'

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE'

export interface RequestOptions {
  url: string
  method?: HttpMethod
  data?: Record<string, unknown> | unknown[] | string
  params?: Record<string, string | number | boolean | undefined | null>
  headers?: Record<string, string>
  auth?: boolean
  skipRefresh?: boolean
  showErrorToast?: boolean
}

function buildUrl(path: string, params?: RequestOptions['params']): string {
  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  const base = `${API_BASE_URL}${normalizedPath}`
  if (!params) {
    return base
  }
  const query = Object.entries(params)
    .filter(([, value]) => value !== undefined && value !== null && `${value}` !== '')
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
    .join('&')
  return query ? `${base}?${query}` : base
}

function parseBody<T>(raw: unknown): ApiResult<T> | null {
  if (!raw) {
    return null
  }
  if (typeof raw === 'string') {
    try {
      return JSON.parse(raw) as ApiResult<T>
    } catch {
      return null
    }
  }
  if (typeof raw === 'object') {
    return raw as ApiResult<T>
  }
  return null
}

let refreshingPromise: Promise<boolean> | null = null

async function tryRefreshToken(): Promise<boolean> {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    clearAuthSession()
    return false
  }
  if (!refreshingPromise) {
    refreshingPromise = new Promise<boolean>((resolve) => {
      uni.request({
        url: buildUrl('/api/auth/refresh'),
        method: 'POST',
        timeout: API_TIMEOUT_MS,
        header: {
          'Content-Type': 'application/json',
          'X-Trace-Id': createTraceId()
        },
        data: { refreshToken },
        success: (res) => {
          const body = parseBody<AuthTokens>(res.data)
          if (res.statusCode >= 200 && res.statusCode < 300 && body?.code === 'OK' && body.data) {
            saveAuthSession(body.data)
            resolve(true)
            return
          }
          clearAuthSession()
          resolve(false)
        },
        fail: () => {
          resolve(false)
        }
      })
    }).finally(() => {
      refreshingPromise = null
    })
  }
  return refreshingPromise
}

function showToastIfNeeded(message: string, show: boolean): void {
  if (!show) {
    return
  }
  uni.showToast({
    title: message.slice(0, 30),
    icon: 'none',
    duration: 2200
  })
}

/**
 * 统一请求封装：
 * 1. 自动注入 X-Trace-Id 与 Authorization: Bearer <accessToken>
 * 2. 解析后端 Result<T> 结构，对 ACCESS_TOKEN_EXPIRED 自动尝试一次 Refresh 轮换
 * 3. 统一抛出 ApiError 并按需提示用户
 */
export async function request<T>(options: RequestOptions): Promise<T> {
  const method = options.method ?? 'GET'
  const shouldAuth = options.auth !== false
  const showErrorToast = options.showErrorToast !== false
  const traceId = createTraceId()

  const headers: Record<string, string> = {
    'X-Trace-Id': traceId,
    ...(options.headers ?? {})
  }
  if (method !== 'GET' && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json'
  }
  if (shouldAuth) {
    const token = getAccessToken()
    if (token) {
      headers.Authorization = `Bearer ${token}`
    }
  }

  return new Promise<T>((resolve, reject) => {
    uni.request({
      url: buildUrl(options.url, options.params),
      method,
      timeout: API_TIMEOUT_MS,
      header: headers,
      data: options.data as string | Record<string, unknown> | undefined,
      success: async (res) => {
        const body = parseBody<T>(res.data)
        const isHttpOk = res.statusCode >= 200 && res.statusCode < 300

        if (isHttpOk && body && body.code === 'OK') {
          resolve(body.data)
          return
        }

        const errorCode = body?.code || `HTTP_${res.statusCode}`
        const errorMessage = body?.message || '服务响应异常，请稍后重试'
        const responseTraceId = body?.traceId || traceId

        if (
          res.statusCode === 401 &&
          shouldAuth &&
          !options.skipRefresh &&
          (errorCode === 'ACCESS_TOKEN_EXPIRED' || errorCode === 'INVALID_ACCESS_TOKEN')
        ) {
          const refreshed = await tryRefreshToken()
          if (refreshed) {
            try {
              const retried = await request<T>({
                ...options,
                skipRefresh: true
              })
              resolve(retried)
              return
            } catch (retryError) {
              reject(retryError)
              return
            }
          }
        }

        const err = new ApiError({
          statusCode: res.statusCode,
          code: errorCode,
          message: errorMessage,
          traceId: responseTraceId
        })
        showToastIfNeeded(errorMessage, showErrorToast)
        reject(err)
      },
      fail: () => {
        const err = new ApiError({
          statusCode: 0,
          code: 'NETWORK_ERROR',
          message: '网络连接失败，请检查服务是否启动',
          traceId
        })
        showToastIfNeeded(err.message, showErrorToast)
        reject(err)
      }
    })
  })
}
