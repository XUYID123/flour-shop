<template>
  <el-container class="admin-shell">
    <el-aside width="220px" class="sidebar no-print">
      <div class="brand">
        <div class="brand-logo">麦</div>
        <div class="brand-text">
          <div class="brand-title">面粉商城</div>
          <div class="brand-sub">商家管理后台</div>
        </div>
      </div>

      <el-menu
        :default-active="route.path"
        router
        background-color="#262018"
        text-color="#d8cbb8"
        active-text-color="#f3c57c"
        class="side-menu"
      >
        <el-menu-item index="/dashboard">
          <el-icon><DataBoard /></el-icon>
          <span>经营概览</span>
        </el-menu-item>
        <el-menu-item index="/orders">
          <el-icon><List /></el-icon>
          <span>订单与发货</span>
        </el-menu-item>
        <el-menu-item index="/products">
          <el-icon><Goods /></el-icon>
          <span>商品与等级价</span>
        </el-menu-item>
        <el-menu-item index="/inventory">
          <el-icon><Box /></el-icon>
          <span>库存与临期</span>
        </el-menu-item>
        <el-menu-item index="/users">
          <el-icon><User /></el-icon>
          <span>客户等级</span>
        </el-menu-item>
        <el-menu-item index="/seckill">
          <el-icon><Timer /></el-icon>
          <span>秒杀活动</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="topbar no-print">
        <div class="page-title">{{ route.meta.title || '商家后台' }}</div>
        <div class="user-box">
          <el-tag type="warning" size="small">ADMIN</el-tag>
          <span class="username">{{ auth.profile?.username }}</span>
          <el-button link type="danger" @click="handleLogout">退出登录</el-button>
        </div>
      </el-header>

      <el-main class="content">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

async function handleLogout() {
  await auth.logout()
  router.replace('/login')
}
</script>

<style scoped>
.admin-shell {
  min-height: 100vh;
}

.sidebar {
  background-color: #262018;
  display: flex;
  flex-direction: column;
}

.brand {
  height: 64px;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.brand-logo {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: #b87a2e;
  color: #fff;
  font-weight: 700;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.brand-title {
  color: #fff;
  font-size: 15px;
  font-weight: 600;
}

.brand-sub {
  color: #b7a892;
  font-size: 11px;
}

.side-menu {
  border-right: none;
  flex: 1;
}

.topbar {
  background: #ffffff;
  border-bottom: 1px solid #e6dfd3;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
}

.page-title {
  font-size: 17px;
  font-weight: 600;
  color: #2b241d;
}

.user-box {
  display: flex;
  align-items: center;
  gap: 12px;
}

.username {
  font-size: 14px;
  color: #4f4439;
}

.content {
  background: #f6f3ee;
  padding: 20px;
}
</style>
