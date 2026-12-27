import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi } from '@/api'
import { clearTokens, getAccessToken, getRefreshToken, saveTokens } from '@/utils/storage'
import type { AuthMe } from '@/types/api'

const ADMIN_GATE_PERMISSIONS = [
  'dashboard:read',
  'order:read:any',
  'product:read:any',
  'product:write',
  'inventory:read',
  'inventory:write',
  'user:read:any'
]

export const useAuthStore = defineStore('admin-auth', () => {
  const token = ref<string>(getAccessToken())
  const profile = ref<AuthMe | null>(null)
  const initialized = ref(false)

  const isAdmin = computed(() => {
    const p = profile.value
    if (!p) return false
    return p.roles.includes('ADMIN') || p.permissions.some((code) => ADMIN_GATE_PERMISSIONS.includes(code))
  })

  const isAuthenticated = computed(() => Boolean(token.value && profile.value && isAdmin.value))

  function hasPermission(code: string): boolean {
    return Boolean(profile.value?.permissions.includes(code))
  }

  async function restoreSession(): Promise<boolean> {
    token.value = getAccessToken()
    if (!token.value) {
      profile.value = null
      initialized.value = true
      return false
    }
    try {
      const me = await authApi.me()
      profile.value = me
      token.value = getAccessToken()
      initialized.value = true
      if (!isAdmin.value) {
        clearTokens()
        token.value = ''
        profile.value = null
        return false
      }
      return true
    } catch {
      clearTokens()
      token.value = ''
      profile.value = null
      initialized.value = true
      return false
    }
  }

  async function login(username: string, password: string): Promise<void> {
    const tokens = await authApi.login(username, password)
    saveTokens(tokens.accessToken, tokens.refreshToken)
    token.value = tokens.accessToken
    try {
      const me = await authApi.me()
      profile.value = me
      initialized.value = true
      if (!isAdmin.value) {
        await logout()
        throw new Error('该账号无商家后台管理权限（仅限 ADMIN 账号登录）')
      }
    } catch (err) {
      clearTokens()
      token.value = ''
      profile.value = null
      throw err
    }
  }

  async function logout(): Promise<void> {
    const rt = getRefreshToken()
    if (rt) {
      await authApi.logout(rt).catch(() => undefined)
    }
    clearTokens()
    token.value = ''
    profile.value = null
  }

  return {
    token,
    profile,
    initialized,
    isAdmin,
    isAuthenticated,
    hasPermission,
    restoreSession,
    login,
    logout
  }
})
