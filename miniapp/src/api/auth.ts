import { request } from '@/utils/request'
import type { AuthTokens } from '@/types/api'
import type { UserVO } from '@/types/domain'

export function loginByPassword(username: string, password: string): Promise<AuthTokens> {
  return request<AuthTokens>({
    url: '/api/auth/login',
    method: 'POST',
    auth: false,
    data: { username, password }
  })
}

export function registerAccount(username: string, password: string): Promise<UserVO> {
  return request<UserVO>({
    url: '/api/v1/users',
    method: 'POST',
    auth: false,
    data: { username, password }
  })
}

export function loginByWechat(code: string, nickname?: string): Promise<AuthTokens> {
  return request<AuthTokens>({
    url: '/api/auth/wechat/login',
    method: 'POST',
    auth: false,
    data: nickname ? { code, nickname } : { code }
  })
}

export function logoutSession(refreshToken: string): Promise<void> {
  return request<void>({
    url: '/api/auth/logout',
    method: 'POST',
    auth: false,
    showErrorToast: false,
    data: { refreshToken }
  })
}
