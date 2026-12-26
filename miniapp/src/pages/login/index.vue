<template>
  <view class="login-page">
    <view class="brand">
      <text class="brand-title">麦香面粉商城</text>
      <text class="brand-sub">B2B / 零售一站式直供 · 新鲜批次溯源</text>
    </view>

    <view class="card">
      <view class="tabs">
        <view class="tab" :class="{ active: mode === 'login' }" @tap="mode = 'login'">账号登录</view>
        <view class="tab" :class="{ active: mode === 'register' }" @tap="mode = 'register'">新户注册</view>
      </view>

      <view class="field">
        <text class="label">用户名</text>
        <input
          v-model="username"
          class="input"
          placeholder="3-32位字母/数字/下划线"
          maxlength="32"
        />
      </view>

      <view class="field">
        <text class="label">密码</text>
        <input
          v-model="password"
          class="input"
          password
          placeholder="8-72位可见字符"
          maxlength="72"
        />
      </view>

      <button class="btn-primary" :loading="submitting" @tap="submitPassword">
        {{ mode === 'login' ? '立即登录' : '注册并登录' }}
      </button>

      <view class="divider">
        <view class="line" />
        <text class="divider-text">快捷登录</text>
        <view class="line" />
      </view>

      <button class="btn-wechat" :loading="wechatLoading" @tap="handleWechatLogin">
        微信一键登录
      </button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()
const mode = ref<'login' | 'register'>('login')
const username = ref('')
const password = ref('')
const submitting = ref(false)
const wechatLoading = ref(false)

function finishLogin() {
  uni.showToast({ title: '登录成功', icon: 'success' })
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack()
  } else {
    uni.switchTab({ url: '/pages/index/index' })
  }
}

async function submitPassword() {
  const name = username.value.trim()
  const pwd = password.value
  if (!/^[A-Za-z0-9_]{3,32}$/.test(name)) {
    uni.showToast({ title: '用户名需为3-32位字母/数字/下划线', icon: 'none' })
    return
  }
  if (!/^[\x21-\x7e]{8,72}$/.test(pwd)) {
    uni.showToast({ title: '密码需为8-72位非空格可见字符', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    if (mode.value === 'login') {
      await authStore.loginPassword(name, pwd)
    } else {
      await authStore.registerAndLogin(name, pwd)
    }
    finishLogin()
  } catch {
    // 错误提示已由 request.ts 统一弹出
  } finally {
    submitting.value = false
  }
}

function handleWechatLogin() {
  wechatLoading.value = true
  uni.login({
    provider: 'weixin',
    success: async (res) => {
      if (!res.code) {
        uni.showToast({ title: '未能获取微信登录凭证', icon: 'none' })
        wechatLoading.value = false
        return
      }
      try {
        await authStore.loginWechat(res.code)
        finishLogin()
      } catch {
        // 后端若未启用微信登录或环境为离线Mock，将由 request.ts 提示
      } finally {
        wechatLoading.value = false
      }
    },
    fail: () => {
      uni.showToast({ title: '当前环境不支持微信登录，请使用账号密码', icon: 'none' })
      wechatLoading.value = false
    }
  })
}
</script>

<style lang="scss" scoped>
.login-page {
  min-height: 100vh;
  padding: 80rpx 36rpx 40rpx;
}

.brand {
  margin-bottom: 48rpx;
}

.brand-title {
  display: block;
  font-size: 46rpx;
  font-weight: 700;
  color: $color-text;
}

.brand-sub {
  display: block;
  margin-top: 10rpx;
  font-size: 26rpx;
  color: $color-text-muted;
}

.card {
  background: $color-surface;
  border-radius: 24rpx;
  padding: 36rpx;
  border: 1rpx solid $color-border;
}

.tabs {
  display: flex;
  margin-bottom: 32rpx;
  border-bottom: 1rpx solid $color-border;
}

.tab {
  flex: 1;
  text-align: center;
  padding: 18rpx 0;
  font-size: 30rpx;
  color: $color-text-muted;

  &.active {
    color: $color-primary-dark;
    font-weight: 600;
    border-bottom: 4rpx solid $color-primary;
  }
}

.field {
  margin-bottom: 24rpx;
}

.label {
  display: block;
  font-size: 24rpx;
  color: $color-text-muted;
  margin-bottom: 10rpx;
}

.input {
  width: 100%;
  height: 84rpx;
  padding: 0 24rpx;
  border-radius: 12rpx;
  background: $color-bg;
  border: 1rpx solid $color-border;
  font-size: 28rpx;
}

.btn-primary {
  margin-top: 16rpx;
  height: 88rpx;
  line-height: 88rpx;
  border-radius: 44rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 600;
}

.divider {
  display: flex;
  align-items: center;
  margin: 36rpx 0 24rpx;
}

.line {
  flex: 1;
  height: 1rpx;
  background: $color-border;
}

.divider-text {
  padding: 0 18rpx;
  font-size: 22rpx;
  color: $color-text-muted;
}

.btn-wechat {
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  background: #07c160;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
}
</style>
