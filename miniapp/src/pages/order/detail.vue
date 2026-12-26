<template>
  <view class="detail-page">
    <view v-if="loading" class="empty">加载订单详情...</view>
    <view v-else-if="!order" class="empty">订单不存在</view>

    <template v-else>
      <view class="card status-card">
        <text class="status-title">{{ formatOrderStatus(order.orderStatus) }}</text>
        <text class="sub">订单号：{{ order.orderNo }}</text>
        <text class="sub">下单时间：{{ formatDateTime(order.createdAt) }}</text>
        <text v-if="order.expiresAt && order.orderStatus === 'UNPAID'" class="sub">
          支付截止：{{ formatDateTime(order.expiresAt) }}
        </text>
      </view>

      <view class="card">
        <text class="section">收货信息</text>
        <text class="line-text">{{ order.address.receiver }} · {{ maskPhone(order.address.phone) }}</text>
        <text class="sub">[{{ order.address.regionCode }}] {{ order.address.detail }}</text>
      </view>

      <view class="card">
        <text class="section">商品明细</text>
        <view v-for="item in order.items" :key="item.skuId" class="item-row">
          <view class="item-info">
            <text class="item-name">{{ item.productName }}</text>
            <text class="sub">{{ item.specName }} · {{ formatWeight(item.weightGram) }} × {{ item.quantity }}</text>
          </view>
          <text class="item-amt">{{ formatFen(item.lineAmountFen) }}</text>
        </view>
        <view class="fee-row">
          <text class="sub">商品总额</text>
          <text>{{ formatFen(order.goodsAmountFen) }}</text>
        </view>
        <view class="fee-row">
          <text class="sub">运费</text>
          <text>{{ formatFen(order.freightAmountFen) }}</text>
        </view>
        <view class="fee-row payable-row">
          <text>应付金额</text>
          <text class="payable">{{ formatFen(order.payableAmountFen) }}</text>
        </view>
      </view>

      <view v-if="order.shipment" class="card">
        <text class="section">物流与批次溯源</text>
        <text class="line-text">{{ order.shipment.carrierCode }} · {{ order.shipment.trackingNo }}</text>
        <view v-for="batch in order.shipment.allocations" :key="batch.batchId" class="batch">
          <text class="sub">批次 {{ batch.batchNo }} × {{ batch.quantity }} 袋（到期 {{ batch.expiresOn }}）</text>
        </view>
      </view>

      <view class="actions">
        <button
          v-if="order.orderStatus === 'UNPAID'"
          class="btn-primary"
          :loading="acting"
          @tap="openPaySheet"
        >
          立即支付
        </button>
        <button
          v-if="order.orderStatus === 'UNPAID' || order.orderStatus === 'PREPARING'"
          class="btn-outline"
          :loading="acting"
          @tap="handleCancel"
        >
          取消订单
        </button>
        <button
          v-if="order.orderStatus === 'SHIPPED'"
          class="btn-primary"
          :loading="acting"
          @tap="handleReceipt"
        >
          确认收货
        </button>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { cancelOrder, confirmOrderReceipt, getOrderDetail } from '@/api/order'
import { createPaymentSession, type PaymentProvider } from '@/api/pay'
import { formatDateTime, formatFen, formatOrderStatus, formatWeight, maskPhone } from '@/utils/format'
import type { OrderView } from '@/types/domain'

const orderNo = ref('')
const order = ref<OrderView | null>(null)
const loading = ref(true)
const acting = ref(false)

async function loadDetail() {
  if (!orderNo.value) {
    loading.value = false
    return
  }
  loading.value = true
  try {
    order.value = await getOrderDetail(orderNo.value)
  } finally {
    loading.value = false
  }
}

function openPaySheet() {
  const options: { label: string; provider: PaymentProvider }[] = [
    { label: '微信支付（JSAPI）', provider: 'WECHAT_JSAPI' },
    { label: '对公转账（待财务确认）', provider: 'CORPORATE_TRANSFER' },
    { label: '月结挂账（待财务确认）', provider: 'MONTHLY_CREDIT' },
    { label: '模拟支付（本地测试）', provider: 'MOCK' }
  ]
  uni.showActionSheet({
    itemList: options.map((o) => o.label),
    success: async (res) => {
      const choice = options[res.tapIndex]
      if (!choice) {
        return
      }
      await initiatePay(choice.provider)
    }
  })
}

async function initiatePay(provider: PaymentProvider) {
  if (!order.value || acting.value) {
    return
  }
  acting.value = true
  try {
    const session = await createPaymentSession(order.value.orderNo, provider)
    if (provider === 'WECHAT_JSAPI' && session.clientParams?.package && session.clientParams?.paySign) {
      uni.requestPayment({
        provider: 'wxpay',
        orderInfo: session.paymentNo,
        timeStamp: session.clientParams.timeStamp || '',
        nonceStr: session.clientParams.nonceStr || '',
        package: session.clientParams.package,
        signType: (session.clientParams.signType as 'RSA' | 'MD5') || 'RSA',
        paySign: session.clientParams.paySign,
        success: () => {
          uni.showToast({ title: '支付已提交', icon: 'success' })
          loadDetail()
        },
        fail: () => {
          uni.showToast({ title: '支付未完成', icon: 'none' })
        }
      })
      return
    }
    if (provider === 'CORPORATE_TRANSFER' || provider === 'MONTHLY_CREDIT') {
      uni.showModal({
        title: '已登记线下结算',
        content: session.clientParams?.bankNote || '请联系管理员确认对公转账/月结收款',
        showCancel: false
      })
      await loadDetail()
      return
    }
    uni.showToast({ title: `已创建支付单 ${session.paymentNo.slice(0, 8)}`, icon: 'success' })
    await loadDetail()
  } finally {
    acting.value = false
  }
}

async function handleCancel() {
  if (!order.value || acting.value) {
    return
  }
  uni.showModal({
    title: '取消订单',
    content: '确认取消当前订单并释放库存吗？',
    success: async (res) => {
      if (!res.confirm || !order.value) {
        return
      }
      acting.value = true
      try {
        await cancelOrder(order.value.orderNo, '买家主动取消')
        uni.showToast({ title: '取消申请已提交', icon: 'success' })
        await loadDetail()
      } finally {
        acting.value = false
      }
    }
  })
}

async function handleReceipt() {
  if (!order.value || acting.value) {
    return
  }
  acting.value = true
  try {
    await confirmOrderReceipt(order.value.orderNo)
    uni.showToast({ title: '已确认收货', icon: 'success' })
    await loadDetail()
  } finally {
    acting.value = false
  }
}

onLoad((query) => {
  orderNo.value = typeof query?.orderNo === 'string' ? query.orderNo : ''
  loadDetail()
})
</script>

<style lang="scss" scoped>
.detail-page {
  min-height: 100vh;
  padding: 20rpx 24rpx 60rpx;
}

.empty {
  text-align: center;
  padding: 100rpx 0;
  color: $color-text-muted;
}

.card {
  margin-bottom: 18rpx;
  padding: 26rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.status-card {
  background: #fbf2e4;
}

.status-title {
  display: block;
  font-size: 36rpx;
  font-weight: 700;
  color: $color-primary-dark;
  margin-bottom: 10rpx;
}

.section {
  display: block;
  font-size: 28rpx;
  font-weight: 600;
  margin-bottom: 12rpx;
}

.line-text {
  display: block;
  font-size: 26rpx;
  margin-bottom: 6rpx;
}

.sub {
  display: block;
  font-size: 24rpx;
  color: $color-text-muted;
  margin-top: 4rpx;
}

.item-row {
  display: flex;
  justify-content: space-between;
  padding: 12rpx 0;
  border-bottom: 1rpx solid $color-bg;
}

.item-info {
  flex: 1;
}

.item-name {
  display: block;
  font-size: 26rpx;
}

.item-amt {
  font-size: 26rpx;
  font-weight: 600;
}

.fee-row {
  display: flex;
  justify-content: space-between;
  margin-top: 12rpx;
  font-size: 26rpx;
}

.payable-row {
  padding-top: 12rpx;
  border-top: 1rpx solid $color-bg;
  font-size: 30rpx;
  font-weight: 700;
}

.payable {
  color: $color-danger;
}

.batch {
  margin-top: 6rpx;
}

.actions {
  display: flex;
  flex-direction: column;
  gap: 16rpx;
  margin-top: 24rpx;
}

.btn-primary {
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 600;
}

.btn-outline {
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
  color: $color-text;
  font-size: 28rpx;
}
</style>
