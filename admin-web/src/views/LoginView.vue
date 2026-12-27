<template>
  <div class="login-shell">
    <div class="login-card">
      <div class="header">
        <div class="logo">麦</div>
        <h1>面粉商城 · 商家管理后台</h1>
        <p>仅限管理员账号（ADMIN）登录，支持管货、调价、批次入库与打单发货</p>
      </div>

      <el-form :model="form" label-position="top" @submit.prevent="handleLogin">
        <el-form-item label="管理员用户名">
          <el-input v-model="form.username" placeholder="请输入用户名" size="large" autocomplete="username" />
        </el-form-item>
        <el-form-item label="登录密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="请输入密码"
            size="large"
            autocomplete="current-password"
          />
        </el-form-item>

        <el-alert v-if="errorMsg" :title="errorMsg" type="error" show-icon :closable="false" style="margin-bottom: 16px" />

        <el-button type="primary" size="large" :loading="loading" native-type="submit" class="submit-btn">
          登录后台
        </el-button>
      </el-form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const form = reactive({ username: '', password: '' })
const loading = ref(false)
const errorMsg = ref('')

async function handleLogin() {
  errorMsg.value = ''
  if (!form.username.trim() || !form.password) {
    errorMsg.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  try {
    await auth.login(form.username.trim(), form.password)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/dashboard'
    router.replace(redirect)
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '登录失败，请检查账号或权限'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-shell {
  min-height: 100vh;
  background: linear-gradient(135deg, #f7f2e8 0%, #eadbc5 100%);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.login-card {
  width: 420px;
  max-width: 100%;
  background: #fff;
  border-radius: 16px;
  padding: 40px 36px;
  box-shadow: 0 18px 40px rgba(43, 36, 29, 0.12);
  border: 1px solid #e6dfd3;
}

.header {
  text-align: center;
  margin-bottom: 28px;
}

.logo {
  width: 52px;
  height: 52px;
  margin: 0 auto 14px;
  border-radius: 12px;
  background: #b87a2e;
  color: #fff;
  font-size: 26px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.header h1 {
  margin: 0;
  font-size: 20px;
  color: #2b241d;
}

.header p {
  margin: 8px 0 0;
  font-size: 13px;
  color: #7a6f63;
}

.submit-btn {
  width: 100%;
  background-color: #b87a2e;
  border-color: #b87a2e;
}
</style>
