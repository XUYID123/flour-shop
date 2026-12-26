<template>
  <view class="detail-page">
    <view v-if="loading" class="loading">加载中...</view>
    <view v-else-if="!product" class="loading">商品不存在或已下架</view>
    <template v-else>
      <image class="banner" :src="product.imageUrl" mode="aspectFill" />

      <view class="panel">
        <view class="price-row">
          <text class="price" :class="{ hidden: isPriceHidden }">
            {{ formatFen(selectedSku?.priceFen, isPriceHidden) }}
          </text>
          <text v-if="product.customerTier" class="tier-badge">{{ product.customerTier }}</text>
        </view>
        <text class="title">{{ product.name }}</text>
        <view class="meta-row">
          <text class="tag">{{ product.brand }}</text>
          <text class="tag">{{ formatGluten(product.glutenType) }}</text>
          <text class="tag">保质期 {{ product.shelfLifeDays }} 天</text>
        </view>
      </view>

      <view class="panel">
        <text class="section-title">选择规格</text>
        <view class="sku-list">
          <view
            v-for="sku in product.skus"
            :key="sku.skuId"
            class="sku-chip"
            :class="{ active: selectedSku?.skuId === sku.skuId }"
            @tap="selectedSkuId = sku.skuId"
          >
            <text class="sku-name">{{ sku.specName }}</text>
            <text class="sku-sub">{{ formatWeight(sku.weightGram) }}</text>
          </view>
        </view>

        <view class="qty-row">
          <text class="section-title">数量（袋）</text>
          <view class="stepper">
            <view class="step-btn" @tap="decreaseQty">-</view>
            <text class="step-val">{{ quantity }}</text>
            <view class="step-btn" @tap="increaseQty">+</view>
          </view>
        </view>
      </view>

      <view class="panel">
        <text class="section-title">商品参数</text>
        <view class="param-line">
          <text class="param-label">适用场景</text>
          <text class="param-value">{{ product.usageText }}</text>
        </view>
        <view class="param-line">
          <text class="param-label">配料表</text>
          <text class="param-value">{{ product.ingredients }}</text>
        </view>
        <view class="param-line">
          <text class="param-label">贮存条件</text>
          <text class="param-value">{{ product.storage }}</text>
        </view>
      </view>

      <view class="footer">
        <view class="cart-link" @tap="goCart">
          <text>购物车</text>
        </view>
        <button class="btn-add" :loading="adding" @tap="addToCart">
          {{ authStore.isLoggedIn ? '加入购物车' : '登录后加购' }}
        </button>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { adjustCartQuantity } from '@/api/cart'
import { getProductDetail } from '@/api/product'
import { useAuthStore } from '@/stores/auth'
import { formatFen, formatGluten, formatWeight } from '@/utils/format'
import type { ProductDetail, SkuItem } from '@/types/domain'

const authStore = useAuthStore()
const product = ref<ProductDetail | null>(null)
const selectedSkuId = ref('')
const quantity = ref(1)
const loading = ref(true)
const adding = ref(false)

const selectedSku = computed<SkuItem | null>(() => {
  if (!product.value?.skus.length) {
    return null
  }
  return product.value.skus.find((s) => s.skuId === selectedSkuId.value) || product.value.skus[0]
})

const isPriceHidden = computed(() =>
  Boolean(selectedSku.value?.priceHidden || selectedSku.value?.priceFen === null)
)

function decreaseQty() {
  if (quantity.value > 1) {
    quantity.value -= 1
  }
}

function increaseQty() {
  if (quantity.value < 100) {
    quantity.value += 1
  }
}

async function addToCart() {
  if (!authStore.isLoggedIn) {
    uni.navigateTo({ url: '/pages/login/index' })
    return
  }
  if (!selectedSku.value) {
    uni.showToast({ title: '暂无可选规格', icon: 'none' })
    return
  }
  adding.value = true
  try {
    await adjustCartQuantity(selectedSku.value.skuId, quantity.value)
    uni.showToast({ title: '已加入购物车', icon: 'success' })
  } finally {
    adding.value = false
  }
}

function goCart() {
  uni.switchTab({ url: '/pages/cart/index' })
}

onLoad(async (query) => {
  const id = typeof query?.id === 'string' ? query.id : ''
  if (!id) {
    loading.value = false
    return
  }
  try {
    const data = await getProductDetail(id)
    product.value = data
    if (data.skus.length > 0) {
      selectedSkuId.value = data.skus[0].skuId
    }
  } finally {
    loading.value = false
  }
})
</script>

<style lang="scss" scoped>
.detail-page {
  min-height: 100vh;
  padding-bottom: 140rpx;
}

.loading {
  padding: 120rpx 0;
  text-align: center;
  color: $color-text-muted;
}

.banner {
  width: 100%;
  height: 520rpx;
  background: #ede6da;
}

.panel {
  margin: 20rpx 24rpx 0;
  padding: 28rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.price-row {
  display: flex;
  align-items: center;
  gap: 16rpx;
}

.price {
  font-size: 42rpx;
  font-weight: 700;
  color: $color-danger;

  &.hidden {
    font-size: 30rpx;
    color: $color-primary-dark;
  }
}

.tier-badge {
  padding: 4rpx 14rpx;
  border-radius: 10rpx;
  background: #f3e4cd;
  color: $color-primary-dark;
  font-size: 22rpx;
}

.title {
  display: block;
  margin-top: 12rpx;
  font-size: 34rpx;
  font-weight: 700;
}

.meta-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  margin-top: 16rpx;
}

.tag {
  padding: 6rpx 16rpx;
  border-radius: 8rpx;
  background: $color-bg;
  color: $color-text-muted;
  font-size: 22rpx;
}

.section-title {
  display: block;
  font-size: 28rpx;
  font-weight: 600;
  margin-bottom: 18rpx;
}

.sku-list {
  display: flex;
  flex-wrap: wrap;
  gap: 16rpx;
}

.sku-chip {
  padding: 14rpx 22rpx;
  border-radius: 12rpx;
  border: 2rpx solid $color-border;
  background: $color-bg;

  &.active {
    border-color: $color-primary;
    background: #fbf2e4;
  }
}

.sku-name {
  display: block;
  font-size: 26rpx;
  font-weight: 600;
}

.sku-sub {
  display: block;
  font-size: 22rpx;
  color: $color-text-muted;
}

.qty-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 28rpx;

  .section-title {
    margin-bottom: 0;
  }
}

.stepper {
  display: flex;
  align-items: center;
  border: 1rpx solid $color-border;
  border-radius: 10rpx;
  overflow: hidden;
}

.step-btn {
  width: 60rpx;
  height: 56rpx;
  line-height: 56rpx;
  text-align: center;
  background: $color-bg;
  font-size: 32rpx;
}

.step-val {
  min-width: 72rpx;
  text-align: center;
  font-size: 28rpx;
}

.param-line {
  display: flex;
  margin-bottom: 14rpx;
  font-size: 26rpx;
}

.param-label {
  width: 140rpx;
  color: $color-text-muted;
  flex-shrink: 0;
}

.param-value {
  flex: 1;
  color: $color-text;
}

.footer {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  gap: 20rpx;
  padding: 18rpx 24rpx 28rpx;
  background: $color-surface;
  border-top: 1rpx solid $color-border;
}

.cart-link {
  width: 140rpx;
  height: 80rpx;
  line-height: 80rpx;
  text-align: center;
  border-radius: 40rpx;
  border: 1rpx solid $color-primary;
  color: $color-primary-dark;
  font-size: 26rpx;
  font-weight: 600;
}

.btn-add {
  flex: 1;
  height: 80rpx;
  line-height: 80rpx;
  border-radius: 40rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
}
</style>
