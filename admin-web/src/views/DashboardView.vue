<template>
  <div class="dashboard">
    <div class="toolbar">
      <span class="tip">实时聚合订单、库存临期与商品在售概况</span>
      <el-button :loading="loading" @click="load">
        <el-icon><Refresh /></el-icon>刷新数据
      </el-button>
    </div>

    <el-row :gutter="16">
      <el-col :xs="24" :sm="12" :md="6">
        <el-card shadow="hover" class="metric-card warn" @click="goOrders('AWAITING_OFFLINE_CONFIRM')">
          <div class="metric-label">待确认线下收款</div>
          <div class="metric-value">{{ summary?.awaitingOfflineConfirmCount ?? '-' }}</div>
          <div class="metric-sub">对公转账 / 月结挂账待核销</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :md="6">
        <el-card shadow="hover" class="metric-card primary" @click="goOrders('PAID')">
          <div class="metric-label">待发货订单</div>
          <div class="metric-value">{{ summary?.pendingShipmentCount ?? '-' }}</div>
          <div class="metric-sub">已付款且库存已确认</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :md="6">
        <el-card shadow="hover" class="metric-card danger" @click="goExpiring">
          <div class="metric-label">30天内临期批次</div>
          <div class="metric-value">{{ summary?.expiringBatchCount30d ?? '-' }}</div>
          <div class="metric-sub">含已到期仍有库存批次</div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :md="6">
        <el-card shadow="hover" class="metric-card success" @click="router.push('/products')">
          <div class="metric-label">在售商品 SPU</div>
          <div class="metric-value">{{ summary?.onSaleProductCount ?? '-' }}</div>
          <div class="metric-sub">待付款订单：{{ summary?.unpaidCount ?? 0 }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top: 16px">
      <el-col :xs="24" :md="12">
        <el-card shadow="never">
          <template #header>今日成交</template>
          <div class="stats-line">
            <div>
              <div class="metric-label">今日已付款订单数</div>
              <div class="stats-num">{{ summary?.todayPaidOrderCount ?? 0 }} 单</div>
            </div>
            <div>
              <div class="metric-label">今日成交金额</div>
              <div class="stats-num money">{{ formatFen(summary?.todayPaidAmountFen ?? 0) }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :md="12">
        <el-card shadow="never">
          <template #header>本月成交</template>
          <div class="stats-line">
            <div>
              <div class="metric-label">本月已付款订单数</div>
              <div class="stats-num">{{ summary?.monthPaidOrderCount ?? 0 }} 单</div>
            </div>
            <div>
              <div class="metric-label">本月成交金额</div>
              <div class="stats-num money">{{ formatFen(summary?.monthPaidAmountFen ?? 0) }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { dashboardApi } from '@/api'
import { formatFen } from '@/utils/format'
import type { DashboardSummary } from '@/types/domain'

const router = useRouter()
const summary = ref<DashboardSummary | null>(null)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    summary.value = await dashboardApi.summary()
  } finally {
    loading.value = false
  }
}

function goOrders(status: string) {
  router.push({ path: '/orders', query: { status } })
}

function goExpiring() {
  router.push({ path: '/inventory', query: { tab: 'batches', filter: 'expiring' } })
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}

.tip {
  color: #7a6f63;
  font-size: 13px;
}

.metric-card {
  cursor: pointer;
  border-top: 3px solid transparent;
  margin-bottom: 12px;
}
.metric-card.warn { border-top-color: #e6a23c; }
.metric-card.primary { border-top-color: #b87a2e; }
.metric-card.danger { border-top-color: #d9534f; }
.metric-card.success { border-top-color: #4caf50; }

.metric-label {
  font-size: 13px;
  color: #7a6f63;
}

.metric-value {
  font-size: 32px;
  font-weight: 700;
  color: #2b241d;
  margin: 8px 0 4px;
}

.metric-sub {
  font-size: 12px;
  color: #9e9183;
}

.stats-line {
  display: flex;
  justify-content: space-around;
  padding: 12px 0;
}

.stats-num {
  font-size: 26px;
  font-weight: 700;
  color: #2b241d;
  margin-top: 6px;
}

.stats-num.money {
  color: #b84b2e;
}
</style>
