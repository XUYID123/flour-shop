import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { loginByPassword, loginByWechat, logoutSession, registerAccount } from '@/api/auth'
import {
  clearAuthSession,
  getAccessToken,
  getRefreshToken,
  getStoredUserInfo,
  saveAuthSession,
  type StoredUserInfo
} from '@/utils/storage'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(getAccessToken())
  const user = ref<StoredUserInfo | null>(getStoredUserInfo())

  const isLoggedIn = computed(() => Boolean(token.value && user.value?.userId))

  function syncFromStorage() {
    token.value = getAccessToken()
    user.value = getStoredUserInfo()
  }

  async function loginPassword(username: string, password: string) {
    const tokens = await loginByPassword(username, password)
    saveAuthSession(tokens)
    token.value = tokens.accessToken
    user.value = { userId: tokens.userId, username: tokens.username }
    return tokens
  }

  async function registerAndLogin(username: string, password: string) {
    await registerAccount(username, password)
    return loginPassword(username, password)
  }

  async function loginWechat(code: string, nickname?: string) {
    const tokens = await loginByWechat(code, nickname)
    saveAuthSession(tokens)
    token.value = tokens.accessToken
    user.value = { userId: tokens.userId, username: tokens.username }
    return tokens
  }

  async function logout() {
    const rt = getRefreshToken()
    if (rt) {
      try {
        await logoutSession(rt)
      } catch {
        // 登出接口异常仍清理本地会话
      }
    }
    clearAuthSession()
    token.value = ''
    user.value = null
  }

  return {
    token,
    user,
    isLoggedIn,
    syncFromStorage,
    loginPassword,
    registerAndLogin,
    loginWechat,
    logout
  }
})
