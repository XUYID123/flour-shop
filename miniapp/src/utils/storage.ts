const ACCESS_TOKEN_KEY = 'flour_access_token'
const REFRESH_TOKEN_KEY = 'flour_refresh_token'
const USER_INFO_KEY = 'flour_user_info'

export interface StoredUserInfo {
  userId: string
  username: string
}

export function getAccessToken(): string {
  const value = uni.getStorageSync(ACCESS_TOKEN_KEY)
  return typeof value === 'string' ? value : ''
}

export function getRefreshToken(): string {
  const value = uni.getStorageSync(REFRESH_TOKEN_KEY)
  return typeof value === 'string' ? value : ''
}

export function getStoredUserInfo(): StoredUserInfo | null {
  const raw = uni.getStorageSync(USER_INFO_KEY)
  if (!raw || typeof raw !== 'object') {
    return null
  }
  const userId = typeof raw.userId === 'string' ? raw.userId : ''
  const username = typeof raw.username === 'string' ? raw.username : ''
  return userId ? { userId, username } : null
}

export function saveAuthSession(tokens: {
  accessToken: string
  refreshToken: string
  userId: string
  username: string
}): void {
  uni.setStorageSync(ACCESS_TOKEN_KEY, tokens.accessToken)
  uni.setStorageSync(REFRESH_TOKEN_KEY, tokens.refreshToken)
  uni.setStorageSync(USER_INFO_KEY, {
    userId: tokens.userId,
    username: tokens.username
  })
}

export function clearAuthSession(): void {
  uni.removeStorageSync(ACCESS_TOKEN_KEY)
  uni.removeStorageSync(REFRESH_TOKEN_KEY)
  uni.removeStorageSync(USER_INFO_KEY)
}
