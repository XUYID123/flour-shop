export interface ApiResult<T> {
  code: string
  message: string
  data: T
  traceId: string
}

export interface AuthTokens {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
  refreshExpiresIn: number
  userId: string
  username: string
}

export interface AuthMe {
  userId: string
  username: string
  nickname: string | null
  phone: string | null
  status: string
  customerTier: string
  roles: string[]
  permissions: string[]
}

export class ApiError extends Error {
  readonly statusCode: number
  readonly code: string
  readonly traceId?: string

  constructor(statusCode: number, code: string, message: string, traceId?: string) {
    super(message || '请求失败')
    this.name = 'ApiError'
    this.statusCode = statusCode
    this.code = code
    this.traceId = traceId
  }
}
