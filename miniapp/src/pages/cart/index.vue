<template>
  <view class="cart-page">
    <view v-if="!authStore.isLoggedIn" class="empty-card">
      <text class="empty-title">请先登录后查看购物车</text>
      <button class="btn-primary" @tap="goLogin">去登录</button>
    </view>

    <view v-else-if="loading && items.length === 0" class="empty-card">
      <text class="empty-title">加载购物车...</text>
    </view>

    <view v-else-if="items.length === 0" class="empty-card">
      <text class="empty-title">购物车还是空的</text>
      <button class="btn-primary" @tap="goShop">去逛面粉</button>
    </view>

    <template v-else>
      <view v-for="item in items" :key="item.skuId" class="item-card">
        <view class="item-main">
          <view class="item-info">
            <text class="item-name">{{ item.productName || `SKU ${item.skuId}` }}</text>
            <text class="item-spec">
              {{ item.specName || '-' }} · {{ formatWeight(item.weightGram) }}/袋
            </text>
            <text v-if="!item.availableForSale" class="warn-tag">暂不可售</text>
          </view>
          <text class="del-btn" @tap="removeItem(item)">删除</text>
        </view>

        <view class="item-bottom">
          <text class="item-price">{{ formatFen(item.priceFen) }}</text>
          <view class="stepper">
            <view class="step-btn" @tap="changeQty(item, -1)">-</view>
            <text class="step-val">{{ item.quantity }}</text>
            <view class="step-btn" @tap="changeQty(item, 1)">+</view>
          </view>
        </view>
      </view>

      <view class="summary-bar">
        <view class="summary-info">
          <text class="summary-total">合计：{{ formatFen(totalAmountFen) }}</text>
          <text class="summary-weight">总重：{{ formatWeight(totalWeightGram) }}（上限 500kg）</text>
        </view>
        <button class="btn-checkout" :disabled="sellableItems.length === 0" @tap="goCheckout">
          去结算 ({{ sellableItems.length }})
        </button>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { adjustCartQuantity, listCartItems, removeCartItem } from '@/api/cart'
import { useAuthStore } from '@/stores/auth'
import { formatFen, formatWeight } from '@/utils/format'
import type { CartItem } from '@/types/domain'

const authStore = useAuthStore()
const items = ref<CartItem[]>([])
const loading = ref(false)
const mutatingSku = ref('')

const sellableItems = computed(() => items.value.filter((i) => i.availableForSale && i.priceFen !== null))

const totalAmountFen = computed(() =>
  sellableItems.value.reduce((sum, i) => sum + (i.priceFen ?? 0) * i.quantity, 0)
)

const totalWeightGram = computed(() =>
  sellableItems.value.reduce((sum, i) => sum + (i.weightGram ?? 0) * i.quantity, 0)
)

async function loadCart() {
  if (!authStore.isLoggedIn) {
    items.value = []
    return
  }
  loading.value = true
  try {
    items.value = await listCartItems()
  } finally {
    loading.value = false
  }
}

async function changeQty(item: CartItem, delta: number) {
  if (mutatingSku.value) {
    return
  }
  const next = item.quantity + delta
  if (next < 1) {
    await removeItem(item)
    return
  }
  if (next > 100) {
    uni.showToast({ title: '单规格最多购买 100 袋', icon: 'none' })
    return
  }
  mutatingSku.value = item.skuId
  try {
    await adjustCartQuantity(item.skuId, delta)
    item.quantity = next
  } finally {
    mutatingSku.value = ''
  }
}

async function removeItem(item: CartItem) {
  if (mutatingSku.value) {
    return
  }
  mutatingSku.value = item.skuId
  try {
    await removeCartItem(item.skuId)
    items.value = items.value.filter((i) => i.skuId !== item.skuId)
  } finally {
    mutatingSku.value = ''
  }
}

function goCheckout() {
  if (totalWeightGram.value > 500_000) {
    uni.showToast({ title: '订单总重不能超过 500kg', icon: 'none' })
    return
  }
  uni.setStorageSync(
    'flour_checkout_items',
    sellableItems.value.map((i) => ({ skuId: i.skuId, quantity: i.quantity }))
  )
  uni.navigateTo({ url: '/pages/order/checkout' })
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

function goShop() {
  uni.switchTab({ url: '/pages/index/index' })
}

onShow(() => {
  authStore.syncFromStorage()
  loadCart()
})
</script>

<style lang="scss" scoped>
.cart-page {
  min-height: 100vh;
  padding: 20rpx 24rpx 160rpx;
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
  margin-bottom: 28rpx;
  color: $color-text-muted;
  font-size: 28rpx;
}

.btn-primary {
  width: 280rpx;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 38rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 28rpx;
}

.item-card {
  margin-bottom: 18rpx;
  padding: 24rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.item-main {
  display: flex;
  justify-content: space-between;
  gap: 16rpx;
}

.item-info {
  flex: 1;
}

.item-name {
  display: block;
  font-size: 30rpx;
  font-weight: 600;
}

.item-spec {
  display: block;
  margin-top: 6rpx;
  font-size: 24rpx;
  color: $color-text-muted;
}

.warn-tag {
  display: inline-block;
  margin-top: 8rpx;
  padding: 2rpx 12rpx;
  border-radius: 8rpx;
  background: #fdecea;
  color: $color-danger;
  font-size: 22rpx;
}

.del-btn {
  font-size: 24rpx;
  color: $color-text-muted;
}

.item-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 20rpx;
}

.item-price {
  font-size: 32rpx;
  font-weight: 700;
  color: $color-danger;
}

.stepper {
  display: flex;
  align-items: center;
  border: 1rpx solid $color-border;
  border-radius: 10rpx;
}

.step-btn {
  width: 56rpx;
  height: 52rpx;
  line-height: 52rpx;
  text-align: center;
  background: $color-bg;
  font-size: 30rpx;
}

.step-val {
  min-width: 64rpx;
  text-align: center;
  font-size: 26rpx;
}

.summary-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  padding: 18rpx 24rpx 28rpx;
  background: $color-surface;
  border-top: 1rpx solid $color-border;
}

.summary-info {
  flex: 1;
}

.summary-total {
  display: block;
  font-size: 30rpx;
  font-weight: 700;
  color: $color-danger;
}

.summary-weight {
  display: block;
  font-size: 22rpx;
  color: $color-text-muted;
}

.btn-checkout {
  height: 78rpx;
  line-height: 78rpx;
  padding: 0 32rpx;
  border-radius: 39rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
}
</style>
