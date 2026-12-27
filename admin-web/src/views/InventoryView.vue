<template>
  <div>
    <el-card shadow="never">
      <div class="top-bar">
        <el-tabs v-model="activeTab" style="flex: 1" @tab-change="onTabChange">
          <el-tab-pane label="SKU 库存汇总" name="skus" />
          <el-tab-pane label="批次明细与临期预警" name="batches" />
        </el-tabs>
        <el-button type="success" @click="openInbound('')">批次入库</el-button>
      </div>

      <template v-if="activeTab === 'skus'">
        <div class="filter-bar">
          <el-input v-model="skuFilter" clearable placeholder="按 SKU ID 筛选" style="width: 180px" @keyup.enter="fetchSkus" />
          <el-button type="primary" @click="fetchSkus">查询</el-button>
        </div>

        <el-table v-loading="loading" :data="skuStocks" border stripe>
          <el-table-column prop="skuId" label="SKU ID" width="100" />
          <el-table-column prop="warehouseId" label="仓库" width="120" />
          <el-table-column prop="available" label="可用库存(袋)" width="130" />
          <el-table-column prop="reserved" label="预占库存(袋)" width="130" />
          <el-table-column prop="committed" label="已确认出库" width="120" />
          <el-table-column prop="unavailable" label="不可售" width="100" />
          <el-table-column label="更新时间" min-width="170">
            <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openInbound(row.skuId)">入库</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <template v-else>
        <div class="filter-bar">
          <el-input v-model="batchSkuFilter" clearable placeholder="按 SKU ID 筛选" style="width: 160px" @keyup.enter="fetchBatches" />
          <el-radio-group v-model="expiryFilter" @change="fetchBatches">
            <el-radio-button value="all">全部批次</el-radio-button>
            <el-radio-button value="expiring">30天内临期</el-radio-button>
            <el-radio-button value="expired">已过期</el-radio-button>
          </el-radio-group>
          <el-button type="primary" @click="fetchBatches">查询</el-button>
        </div>

        <el-table v-loading="loading" :data="batches" border stripe>
          <el-table-column prop="batchNo" label="生产批号" min-width="150" />
          <el-table-column prop="skuId" label="SKU ID" width="90" />
          <el-table-column prop="warehouseId" label="仓库" width="110" />
          <el-table-column prop="manufacturedOn" label="生产日期" width="115" />
          <el-table-column prop="expiresOn" label="到期日期" width="115" />
          <el-table-column label="剩余天数" width="110">
            <template #default="{ row }">
              <el-tag v-if="row.daysToExpire <= 0" type="danger">已过期</el-tag>
              <el-tag v-else-if="row.daysToExpire <= 30" type="warning">{{ row.daysToExpire }} 天</el-tag>
              <span v-else>{{ row.daysToExpire }} 天</span>
            </template>
          </el-table-column>
          <el-table-column prop="available" label="可用" width="80" />
          <el-table-column prop="reserved" label="预占" width="80" />
          <el-table-column prop="qualityStatus" label="品质状态" width="100" />
        </el-table>
      </template>
    </el-card>

    <!-- 批次入库弹窗 -->
    <el-dialog v-model="inboundDialog.visible" title="FEFO 批次入库" width="480px">
      <el-form label-width="110px">
        <el-form-item label="SKU ID">
          <el-input v-model="inboundDialog.skuId" placeholder="正整数 SKU ID" />
        </el-form-item>
        <el-form-item label="仓库编码">
          <el-input v-model="inboundDialog.warehouseId" placeholder="WH-SH-01" />
        </el-form-item>
        <el-form-item label="生产批号">
          <el-input v-model="inboundDialog.batchNo" maxlength="64" placeholder="如 B-20261227-01" />
        </el-form-item>
        <el-form-item label="生产日期">
          <el-date-picker v-model="inboundDialog.manufacturedOn" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="到期日期">
          <el-date-picker v-model="inboundDialog.expiresOn" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="入库数量(袋)">
          <el-input-number v-model="inboundDialog.quantity" :min="1" :max="100000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="inboundDialog.visible = false">取消</el-button>
        <el-button type="success" :loading="inboundDialog.submitting" @click="submitInbound">确认入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { inventoryApi } from '@/api'
import { createIdempotencyKey, formatDateTime } from '@/utils/format'
import type { SkuStockSummary, StockBatchView } from '@/types/domain'

const route = useRoute()
const activeTab = ref(route.query.tab === 'batches' ? 'batches' : 'skus')
const loading = ref(false)
const skuFilter = ref('')
const batchSkuFilter = ref('')
const expiryFilter = ref(route.query.filter === 'expiring' ? 'expiring' : 'all')

const skuStocks = ref<SkuStockSummary[]>([])
const batches = ref<StockBatchView[]>([])

const inboundDialog = reactive({
  visible: false,
  skuId: '',
  warehouseId: 'WH-SH-01',
  batchNo: '',
  manufacturedOn: '',
  expiresOn: '',
  quantity: 50,
  idempotencyKey: '',
  submitting: false
})

async function fetchSkus() {
  loading.value = true
  try {
    skuStocks.value = await inventoryApi.listSkus(skuFilter.value.trim() || undefined)
  } finally {
    loading.value = false
  }
}

async function fetchBatches() {
  loading.value = true
  try {
    batches.value = await inventoryApi.listBatches({
      skuId: batchSkuFilter.value.trim() || undefined,
      expiringWithinDays: expiryFilter.value === 'expiring' ? 30 : undefined,
      expiredOnly: expiryFilter.value === 'expired'
    })
  } finally {
    loading.value = false
  }
}

function onTabChange() {
  if (activeTab.value === 'skus') {
    fetchSkus()
  } else {
    fetchBatches()
  }
}

function openInbound(skuId: string) {
  inboundDialog.skuId = skuId
  inboundDialog.warehouseId = 'WH-SH-01'
  inboundDialog.batchNo = ''
  inboundDialog.manufacturedOn = new Date().toISOString().slice(0, 10)
  const exp = new Date()
  exp.setDate(exp.getDate() + 180)
  inboundDialog.expiresOn = exp.toISOString().slice(0, 10)
  inboundDialog.quantity = 50
  inboundDialog.idempotencyKey = createIdempotencyKey('batch')
  inboundDialog.visible = true
}

async function submitInbound() {
  if (!inboundDialog.skuId.trim() || !inboundDialog.batchNo.trim() || !inboundDialog.manufacturedOn || !inboundDialog.expiresOn) {
    ElMessage.warning('请填写完整的 SKU ID、批号、生产日期和到期日期')
    return
  }
  inboundDialog.submitting = true
  try {
    await inventoryApi.inboundBatch(
      {
        skuId: inboundDialog.skuId.trim(),
        warehouseId: inboundDialog.warehouseId.trim(),
        batchNo: inboundDialog.batchNo.trim(),
        manufacturedOn: inboundDialog.manufacturedOn,
        expiresOn: inboundDialog.expiresOn,
        quantity: inboundDialog.quantity
      },
      inboundDialog.idempotencyKey
    )
    ElMessage.success('批次入库成功')
    inboundDialog.visible = false
    onTabChange()
  } finally {
    inboundDialog.submitting = false
  }
}

onMounted(onTabChange)
</script>

<style scoped>
.top-bar {
  display: flex;
  align-items: center;
  gap: 16px;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}
</style>
