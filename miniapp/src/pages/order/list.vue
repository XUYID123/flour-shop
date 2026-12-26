<template>
  <view class="orders-page">
    <view v-if="!authStore.isLoggedIn" class="empty-card">
      <text class="empty-title">请先登录后查看订单</text>
      <button class="btn-primary" @tap="goLogin">去登录</button>
    </view>

    <template v-else>
      <scroll-view class="status-tabs" scroll-x>
        <view
          v-for="tab in tabs"
          :key="tab.value"
          class="tab"
          :class="{ active: activeStatus === tab.value }"
          @tap="selectStatus(tab.value)"
        >
          {{ tab.label }}
        </view>
      </scroll-view>

      <view v-if="loading && orders.length === 0" class="empty">加载订单...</view>
      <view v-else-if="orders.length === 0" class="empty">暂无订单</view>

      <view v-else>
        <view v-for="order in orders" :key="order.orderNo" class="order-card" @tap="goDetail(order.orderNo)">
          <view class="order-head">
            <text class="order-no">单号：{{ order.orderNo.slice(0, 12) }}...</text>
            <text class="status">{{ formatOrderStatus(order.orderStatus) }}</text>
          </view>
          <view class="order-body">
            <text class="summary">{{ order.items.length }} 种规格 · {{ formatWeight(order.totalWeightGram) }}</text>
            <text class="amount">{{ formatFen(order.payableAmountFen) }}</text>
          </view>
          <text class="time">{{ formatDateTime(order.createdAt) }}</text>
        </view>

        <view v-if="hasMore" class="load-more" @tap="loadMore">
          <text>{{ loading ? '加载中...' : '加载更多' }}</text>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { listOrders } from '@/api/order'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatFen, formatOrderStatus, formatWeight } from '@/utils/format'
import type { OrderView } from '@/types/domain'

const authStore = useAuthStore()
const tabs = [
  { label: '全部', value: '' },
  { label: '待支付', value: 'UNPAID' },
  { label: '待收款确认', value: 'AWAITING_OFFLINE_CONFIRM' },
  { label: '待发货', value: 'PAID' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' }
]
const activeStatus = ref('')
const orders = ref<OrderView[]>([])
const nextCursor = ref<string | null>(null)
const hasMore = ref(false)
const loading = ref(false)

async function fetchOrders(reset: boolean) {
  if (!authStore.isLoggedIn || loading.value) {
    return
  }
  loading.value = true
  try {
    const res = await listOrders({
      status: activeStatus.value || undefined,
      cursor: reset ? undefined : nextCursor.value || undefined,
      size: 20
    })
    orders.value = reset ? res.items : orders.value.concat(res.items)
    nextCursor.value = res.nextCursor
    hasMore.value = res.hasMore
  } finally {
    loading.value = false
    uni.stopPullDownRefresh()
  }
}

function selectStatus(status: string) {
  activeStatus.value = status
  fetchOrders(true)
}

function loadMore() {
  if (hasMore.value) {
    fetchOrders(false)
  }
}

function goDetail(orderNo: string) {
  uni.navigateTo({ url: `/pages/order/detail?orderNo=${encodeURIComponent(orderNo)}` })
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

onShow(() => {
  authStore.syncFromStorage()
  fetchOrders(true)
})

onPullDownRefresh(() => {
  fetchOrders(true)
})
</script>

<style lang="scss" scoped>
.orders-page {
  min-height: 100vh;
  padding: 20rpx 24rpx 40rpx;
}

.status-tabs {
  white-space: nowrap;
  margin-bottom: 20rpx;
}

.tab {
  display: inline-block;
  margin-right: 16rpx;
  padding: 10rpx 22rpx;
  border-radius: 26rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
  font-size: 24rpx;
  color: $color-text-muted;

  &.active {
    background: $color-primary;
    border-color: $color-primary;
    color: #ffffff;
    font-weight: 600;
  }
}

.order-card {
  margin-bottom: 18rpx;
  padding: 24rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.order-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.order-no {
  font-size: 24rpx;
  color: $color-text-muted;
}

.status {
  font-size: 26rpx;
  font-weight: 600;
  color: $color-primary-dark;
}

.order-body {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 14rpx;
}

.summary {
  font-size: 26rpx;
}

.amount {
  font-size: 32rpx;
  font-weight: 700;
  color: $color-danger;
}

.time {
  display: block;
  margin-top: 10rpx;
  font-size: 22rpx;
  color: $color-text-muted;
}

.empty-card {
  margin-top: 80rpx;
  padding: 60rpx 36rpx;
  border-radius: 20rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
  text-align: center;
}

.empty-title {
  display: block;
  margin-bottom: 24rpx;
  color: $color-text-muted;
}

.btn-primary {
  width: 260rpx;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 38rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 28rpx;
}

.empty,
.load-more {
  text-align: center;
  padding: 40rpx 0;
  color: $color-text-muted;
  font-size: 26rpx;
}
</style>
