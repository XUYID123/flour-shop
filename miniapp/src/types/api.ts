/**
 * 与后端 com.dong.flourshop.common.result.Result<T> 严格对齐的统一响应结构。
 */
export interface ApiResult<T> {
  code: string
  message: string
  data: T
  traceId: string
}

/**
 * 与后端 com.dong.flourshop.user.vo.AuthTokensVO 对齐的双 Token 响应。
 */
export interface AuthTokens {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
  refreshExpiresIn: number
  userId: string
  username: string
}

export interface ApiErrorPayload {
  statusCode: number
  code: string
  message: string
  traceId?: string
}

export class ApiError extends Error {
  readonly statusCode: number
  readonly code: string
  readonly traceId?: string

  constructor(payload: ApiErrorPayload) {
    super(payload.message || '请求失败')
    this.name = 'ApiError'
    this.statusCode = payload.statusCode
    this.code = payload.code
    this.traceId = payload.traceId
  }
}
