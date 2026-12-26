<template>
  <view class="checkout-page">
    <view class="card" @tap="chooseAddress">
      <template v-if="selectedAddress">
        <view class="row">
          <text class="bold">{{ selectedAddress.receiver }}</text>
          <text class="muted">{{ maskPhone(selectedAddress.phone) }}</text>
          <text class="change">更换 &gt;</text>
        </view>
        <text class="addr-text">[{{ selectedAddress.regionCode }}] {{ selectedAddress.detail }}</text>
      </template>
      <text v-else class="empty-addr">点击选择收货地址 &gt;</text>
    </view>

    <view v-if="quoteLoading" class="card muted">正在计算最新报价与运费...</view>

    <template v-else-if="quote">
      <view class="card">
        <text class="section">商品清单</text>
        <view v-for="line in quote.items" :key="line.skuId" class="line">
          <view class="line-info">
            <text class="line-name">{{ line.productName }}</text>
            <text class="muted">{{ line.specName }} · {{ formatWeight(line.weightGram) }} × {{ line.quantity }}</text>
          </view>
          <text class="line-price">{{ formatFen(line.lineAmountFen) }}</text>
        </view>
      </view>

      <view class="card">
        <view class="fee-row">
          <text class="muted">商品总额</text>
          <text>{{ formatFen(quote.goodsAmountFen) }}</text>
        </view>
        <view class="fee-row">
          <text class="muted">运费（{{ formatWeight(quote.totalWeightGram) }}）</text>
          <text>{{ formatFen(quote.freightAmountFen) }}</text>
        </view>
        <view class="fee-row total">
          <text>应付金额</text>
          <text class="payable">{{ formatFen(quote.payableAmountFen) }}</text>
        </view>
      </view>
    </template>

    <view class="footer">
      <text class="footer-total">{{ quote ? formatFen(quote.payableAmountFen) : '-' }}</text>
      <button class="btn-submit" :disabled="!quote || submitting" :loading="submitting" @tap="submitOrder">
        提交订单
      </button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listAddresses } from '@/api/address'
import { createCheckoutQuote, createOrder, type PurchaseItemInput } from '@/api/order'
import { formatFen, formatWeight, maskPhone } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/trace'
import type { AddressVO, CheckoutQuote } from '@/types/domain'

const addresses = ref<AddressVO[]>([])
const selectedAddressId = ref('')
const items = ref<PurchaseItemInput[]>([])
const quote = ref<CheckoutQuote | null>(null)
const quoteLoading = ref(false)
const submitting = ref(false)
const pendingIdempotencyKey = ref('')

const selectedAddress = computed(() =>
  addresses.value.find((a) => a.addressId === selectedAddressId.value) || null
)

async function refreshQuote() {
  if (!selectedAddressId.value || items.value.length === 0) {
    quote.value = null
    return
  }
  quoteLoading.value = true
  try {
    quote.value = await createCheckoutQuote(selectedAddressId.value, items.value)
    pendingIdempotencyKey.value = createIdempotencyKey('ord')
  } catch {
    quote.value = null
  } finally {
    quoteLoading.value = false
  }
}

async function init() {
  const storedItems = uni.getStorageSync('flour_checkout_items')
  items.value = Array.isArray(storedItems) ? storedItems : []
  addresses.value = await listAddresses()
  const picked = uni.getStorageSync('flour_selected_address_id')
  if (picked && addresses.value.some((a) => a.addressId === picked)) {
    selectedAddressId.value = picked
  } else {
    const def = addresses.value.find((a) => a.isDefault) || addresses.value[0]
    selectedAddressId.value = def ? def.addressId : ''
  }
  await refreshQuote()
}

function chooseAddress() {
  uni.navigateTo({ url: '/pages/address/list?mode=select' })
}

async function submitOrder() {
  if (!quote.value || submitting.value) {
    return
  }
  submitting.value = true
  try {
    const order = await createOrder(quote.value.quoteId, pendingIdempotencyKey.value)
    uni.removeStorageSync('flour_checkout_items')
    uni.redirectTo({ url: `/pages/order/detail?orderNo=${encodeURIComponent(order.orderNo)}` })
  } finally {
    submitting.value = false
  }
}

onShow(() => {
  init()
})
</script>

<style lang="scss" scoped>
.checkout-page {
  min-height: 100vh;
  padding: 20rpx 24rpx 140rpx;
}

.card {
  margin-bottom: 18rpx;
  padding: 26rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.row {
  display: flex;
  align-items: center;
  gap: 16rpx;
}

.bold {
  font-size: 30rpx;
  font-weight: 600;
}

.muted {
  color: $color-text-muted;
  font-size: 24rpx;
}

.change {
  margin-left: auto;
  color: $color-primary-dark;
  font-size: 24rpx;
}

.addr-text {
  display: block;
  margin-top: 10rpx;
  font-size: 26rpx;
}

.empty-addr {
  color: $color-primary-dark;
  font-size: 28rpx;
}

.section {
  display: block;
  font-size: 28rpx;
  font-weight: 600;
  margin-bottom: 16rpx;
}

.line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12rpx 0;
  border-bottom: 1rpx solid $color-bg;
}

.line-info {
  flex: 1;
}

.line-name {
  display: block;
  font-size: 26rpx;
}

.line-price {
  font-size: 26rpx;
  font-weight: 600;
}

.fee-row {
  display: flex;
  justify-content: space-between;
  margin-bottom: 12rpx;
  font-size: 26rpx;

  &.total {
    margin-top: 12rpx;
    padding-top: 14rpx;
    border-top: 1rpx solid $color-bg;
    font-size: 30rpx;
    font-weight: 700;
  }
}

.payable {
  color: $color-danger;
}

.footer {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18rpx 24rpx 28rpx;
  background: $color-surface;
  border-top: 1rpx solid $color-border;
}

.footer-total {
  font-size: 34rpx;
  font-weight: 700;
  color: $color-danger;
}

.btn-submit {
  height: 80rpx;
  line-height: 80rpx;
  padding: 0 40rpx;
  border-radius: 40rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
}
</style>
