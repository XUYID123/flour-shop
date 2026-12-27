<template>
  <div>
    <el-card shadow="never" class="no-print">
      <div class="filter-bar">
        <el-select v-model="filters.status" clearable placeholder="全部订单状态" style="width: 170px" @change="search">
          <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-input v-model="filters.orderNo" clearable placeholder="按完整订单号查询" style="width: 280px" @keyup.enter="search" />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="exportCsv">导出当前列表 CSV</el-button>
      </div>

      <el-table v-loading="loading" :data="orders" border stripe style="width: 100%">
        <el-table-column prop="orderNo" label="订单号" min-width="220" />
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.orderStatus)">{{ formatOrderStatus(row.orderStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="库存 / 支付" width="170">
          <template #default="{ row }">{{ row.inventoryStatus }} / {{ row.paymentStatus }}</template>
        </el-table-column>
        <el-table-column label="总重" width="100">
          <template #default="{ row }">{{ formatWeight(row.totalWeightGram) }}</template>
        </el-table-column>
        <el-table-column label="应付金额" width="110">
          <template #default="{ row }">{{ formatFen(row.payableAmountFen) }}</template>
        </el-table-column>
        <el-table-column label="收货人" width="140">
          <template #default="{ row }">{{ row.address.receiver }}</template>
        </el-table-column>
        <el-table-column label="下单时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row.orderNo)">详情/打单</el-button>
            <el-button
              v-if="row.orderStatus === 'AWAITING_OFFLINE_CONFIRM'"
              link
              type="warning"
              @click="openOfflineConfirm(row)"
            >
              确认收款
            </el-button>
            <el-button
              v-if="row.orderStatus === 'PAID' && row.inventoryStatus === 'CONFIRMED'"
              link
              type="success"
              @click="openShipDialog(row)"
            >
              登记发货
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-button :disabled="cursorHistory.length === 0" @click="prevPage">上一页</el-button>
        <el-button :disabled="!hasMore" @click="nextPage">下一页</el-button>
      </div>
    </el-card>

    <!-- 订单详情与打印送货单抽屉 -->
    <el-drawer v-model="drawerVisible" title="订单详情 / 送货单" size="680px">
      <template v-if="activeOrder">
        <div class="drawer-actions no-print">
          <el-button
            v-if="activeOrder.orderStatus === 'AWAITING_OFFLINE_CONFIRM'"
            type="warning"
            @click="openOfflineConfirm(activeOrder)"
          >
            确认线下收款
          </el-button>
          <el-button
            v-if="activeOrder.orderStatus === 'PAID' && activeOrder.inventoryStatus === 'CONFIRMED'"
            type="success"
            @click="openShipDialog(activeOrder)"
          >
            登记发货
          </el-button>
          <el-button type="primary" @click="printDeliveryNote">打印送货单 (A4)</el-button>
        </div>

        <div class="delivery-note">
          <div class="note-header">
            <h2>面粉商城 · 送货单</h2>
            <div>单号：{{ activeOrder.orderNo }}</div>
            <div>状态：{{ formatOrderStatus(activeOrder.orderStatus) }} ｜ 下单：{{ formatDateTime(activeOrder.createdAt) }}</div>
          </div>

          <el-descriptions :column="2" border size="small" style="margin: 14px 0">
            <el-descriptions-item label="收货人">{{ activeOrder.address.receiver }}</el-descriptions-item>
            <el-descriptions-item label="联系电话">{{ activeOrder.address.phone }}</el-descriptions-item>
            <el-descriptions-item label="收货地址" :span="2">
              [{{ activeOrder.address.regionCode }}] {{ activeOrder.address.detail }}
            </el-descriptions-item>
            <el-descriptions-item label="商品金额">{{ formatFen(activeOrder.goodsAmountFen) }}</el-descriptions-item>
            <el-descriptions-item label="运费">{{ formatFen(activeOrder.freightAmountFen) }}</el-descriptions-item>
            <el-descriptions-item label="应付金额">{{ formatFen(activeOrder.payableAmountFen) }}</el-descriptions-item>
            <el-descriptions-item label="总重量">{{ formatWeight(activeOrder.totalWeightGram) }}</el-descriptions-item>
          </el-descriptions>

          <el-table :data="activeOrder.items" border size="small">
            <el-table-column prop="productName" label="品名" />
            <el-table-column prop="specName" label="规格" width="100" />
            <el-table-column label="单价" width="90">
              <template #default="{ row }">{{ formatFen(row.unitPriceFen) }}</template>
            </el-table-column>
            <el-table-column prop="quantity" label="袋数" width="60" />
            <el-table-column label="小计" width="100">
              <template #default="{ row }">{{ formatFen(row.lineAmountFen) }}</template>
            </el-table-column>
          </el-table>

          <div v-if="activeBatches.length > 0" style="margin-top: 14px">
            <div class="sub-title">FEFO 出库批次溯源</div>
            <el-table :data="activeBatches" border size="small">
              <el-table-column prop="skuId" label="SKU ID" width="90" />
              <el-table-column prop="batchNo" label="批号" />
              <el-table-column prop="quantity" label="数量" width="70" />
              <el-table-column prop="expiresOn" label="到期日" width="110" />
            </el-table>
          </div>

          <div v-if="activeOrder.shipment" class="ship-box">
            物流 / 自送：{{ activeOrder.shipment.carrierCode }} ｜ 单号/车牌：{{ activeOrder.shipment.trackingNo }} ｜
            发货时间：{{ formatDateTime(activeOrder.shipment.shippedAt) }}
          </div>

          <div class="sign-line">
            <span>发货经手人：________________</span>
            <span>客户签收：________________</span>
            <span>日期：____年__月__日</span>
          </div>
        </div>
      </template>
    </el-drawer>

    <!-- 线下收款确认弹窗 -->
    <el-dialog v-model="offlineDialog.visible" title="确认线下收款（对公转账 / 月结）" width="460px">
      <p>订单号：<strong>{{ offlineDialog.orderNo }}</strong></p>
      <p>应付金额：<strong style="color: #b84b2e">{{ formatFen(offlineDialog.amountFen) }}</strong></p>
      <el-form label-position="top">
        <el-form-item label="银行流水号 / 核销凭证号（必填）">
          <el-input v-model="offlineDialog.referenceNo" placeholder="如 BANK-20261227-001" maxlength="64" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="offlineDialog.visible = false">取消</el-button>
        <el-button type="warning" :loading="offlineDialog.submitting" @click="submitOfflineConfirm">
          确认已收到款项
        </el-button>
      </template>
    </el-dialog>

    <!-- 登记发货弹窗 -->
    <el-dialog v-model="shipDialog.visible" title="登记发货" width="460px">
      <p>订单号：<strong>{{ shipDialog.orderNo }}</strong></p>
      <el-form label-position="top">
        <el-form-item label="承运商编码 / 自送标识（大写字母/数字/_/-）">
          <el-input v-model="shipDialog.carrierCode" placeholder="如 SF / SELF_DELIVERY" maxlength="30" />
        </el-form-item>
        <el-form-item label="运单号 / 车牌号">
          <el-input v-model="shipDialog.trackingNo" placeholder="如 SF123456789" maxlength="100" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shipDialog.visible = false">取消</el-button>
        <el-button type="success" :loading="shipDialog.submitting" @click="submitShip">确认发货</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { orderApi } from '@/api'
import { downloadCsv } from '@/utils/csv'
import { createIdempotencyKey, formatDateTime, formatFen, formatOrderStatus, formatWeight } from '@/utils/format'
import type { OrderView } from '@/types/domain'

const route = useRoute()
const statusOptions = [
  { label: '待付款', value: 'UNPAID' },
  { label: '待确认收款', value: 'AWAITING_OFFLINE_CONFIRM' },
  { label: '已付款待发货', value: 'PAID' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已关闭', value: 'CLOSED' }
]

const filters = reactive({
  status: typeof route.query.status === 'string' ? route.query.status : '',
  orderNo: ''
})

const orders = ref<OrderView[]>([])
const loading = ref(false)
const currentCursor = ref<string | undefined>(undefined)
const nextCursor = ref<string | null>(null)
const hasMore = ref(false)
const cursorHistory = ref<(string | undefined)[]>([])

const drawerVisible = ref(false)
const activeOrder = ref<OrderView | null>(null)

const activeBatches = computed(() =>
  activeOrder.value?.shipment?.allocations || activeOrder.value?.allocation?.allocations || []
)

const offlineDialog = reactive({
  visible: false,
  orderNo: '',
  amountFen: 0,
  referenceNo: '',
  submitting: false
})

const shipDialog = reactive({
  visible: false,
  orderNo: '',
  carrierCode: 'SF',
  trackingNo: '',
  idempotencyKey: '',
  submitting: false
})

function statusTagType(status: string): 'primary' | 'success' | 'warning' | 'danger' | 'info' {
  switch (status) {
    case 'AWAITING_OFFLINE_CONFIRM': return 'warning'
    case 'PAID': return 'primary'
    case 'SHIPPED':
    case 'COMPLETED': return 'success'
    case 'FAILED':
    case 'CLOSED': return 'info'
    default: return 'warning'
  }
}

async function fetchList(cursor?: string) {
  loading.value = true
  try {
    const res = await orderApi.list({
      status: filters.status || undefined,
      orderNo: filters.orderNo.trim() || undefined,
      cursor,
      size: 20
    })
    orders.value = res.items
    currentCursor.value = cursor
    nextCursor.value = res.nextCursor
    hasMore.value = res.hasMore
  } finally {
    loading.value = false
  }
}

function search() {
  cursorHistory.value = []
  fetchList(undefined)
}

function nextPage() {
  if (!hasMore.value || !nextCursor.value) return
  cursorHistory.value.push(currentCursor.value)
  fetchList(nextCursor.value)
}

function prevPage() {
  if (cursorHistory.value.length === 0) return
  const prev = cursorHistory.value.pop()
  fetchList(prev)
}

async function openDetail(orderNo: string) {
  activeOrder.value = await orderApi.detail(orderNo)
  drawerVisible.value = true
}

function openOfflineConfirm(row: OrderView) {
  offlineDialog.orderNo = row.orderNo
  offlineDialog.amountFen = row.payableAmountFen
  offlineDialog.referenceNo = `BANK-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}-01`
  offlineDialog.visible = true
}

async function submitOfflineConfirm() {
  if (!offlineDialog.referenceNo.trim()) {
    ElMessage.warning('请填写银行流水号或核销凭证号')
    return
  }
  offlineDialog.submitting = true
  try {
    await orderApi.confirmOfflinePayment(offlineDialog.orderNo, offlineDialog.referenceNo.trim())
    ElMessage.success('已确认收款')
    offlineDialog.visible = false
    await fetchList(currentCursor.value)
    if (drawerVisible.value && activeOrder.value?.orderNo === offlineDialog.orderNo) {
      activeOrder.value = await orderApi.detail(offlineDialog.orderNo)
    }
  } finally {
    offlineDialog.submitting = false
  }
}

function openShipDialog(row: OrderView) {
  shipDialog.orderNo = row.orderNo
  shipDialog.carrierCode = 'SF'
  shipDialog.trackingNo = ''
  shipDialog.idempotencyKey = createIdempotencyKey('ship')
  shipDialog.visible = true
}

async function submitShip() {
  if (!shipDialog.carrierCode.trim() || !shipDialog.trackingNo.trim()) {
    ElMessage.warning('请填写承运商编码和运单号/车牌号')
    return
  }
  shipDialog.submitting = true
  try {
    await orderApi.ship(
      shipDialog.orderNo,
      shipDialog.carrierCode.trim().toUpperCase(),
      shipDialog.trackingNo.trim(),
      shipDialog.idempotencyKey
    )
    ElMessage.success('发货登记成功')
    shipDialog.visible = false
    await fetchList(currentCursor.value)
    if (drawerVisible.value && activeOrder.value?.orderNo === shipDialog.orderNo) {
      activeOrder.value = await orderApi.detail(shipDialog.orderNo)
    }
  } finally {
    shipDialog.submitting = false
  }
}

function printDeliveryNote() {
  window.print()
}

function exportCsv() {
  const headers = ['订单号', '状态', '库存状态', '支付状态', '总重(kg)', '商品金额(元)', '运费(元)', '应付金额(元)', '收货人', '手机号', '下单时间']
  const rows = orders.value.map((o) => [
    o.orderNo,
    formatOrderStatus(o.orderStatus),
    o.inventoryStatus,
    o.paymentStatus,
    (o.totalWeightGram / 1000).toFixed(2),
    (o.goodsAmountFen / 100).toFixed(2),
    (o.freightAmountFen / 100).toFixed(2),
    (o.payableAmountFen / 100).toFixed(2),
    o.address.receiver,
    o.address.phone,
    formatDateTime(o.createdAt)
  ])
  downloadCsv(`flour-orders-${new Date().toISOString().slice(0, 10)}.csv`, headers, rows)
}

onMounted(() => fetchList(undefined))
</script>

<style scoped>
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
}

.drawer-actions {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
}

.note-header h2 {
  margin: 0 0 6px;
  text-align: center;
}

.sub-title {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 6px;
}

.ship-box {
  margin-top: 14px;
  padding: 10px 12px;
  background: #f6f3ee;
  border-radius: 6px;
  font-size: 13px;
}

.sign-line {
  display: flex;
  justify-content: space-between;
  margin-top: 28px;
  font-size: 13px;
}
</style>
