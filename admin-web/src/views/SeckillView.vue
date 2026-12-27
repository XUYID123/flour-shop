<template>
  <el-card shadow="never" style="max-width: 640px">
    <template #header>创建限时秒杀活动</template>

    <el-alert
      title="创建后将在事务提交后自动预热 Redis 秒杀配额（需后端开启 FLOUR_SECKILL_ENABLED=true）"
      type="info"
      show-icon
      :closable="false"
      style="margin-bottom: 18px"
    />

    <el-form label-width="130px">
      <el-form-item label="活动 ID（可选）">
        <el-input v-model="form.campaignId" placeholder="留空由后端自动生成" />
      </el-form-item>
      <el-form-item label="SKU ID">
        <el-input v-model="form.skuId" placeholder="如 1" />
      </el-form-item>
      <el-form-item label="秒杀价（元）">
        <el-input v-model="form.priceYuan" placeholder="如 19.90" />
      </el-form-item>
      <el-form-item label="活动总配额（袋）">
        <el-input-number v-model="form.totalQuota" :min="1" :max="100000" />
      </el-form-item>
      <el-form-item label="每人限购（袋）">
        <el-input-number v-model="form.maxPerUser" :min="1" :max="100" />
      </el-form-item>
      <el-form-item label="开始时间">
        <el-date-picker v-model="form.startsAt" type="datetime" style="width: 100%" />
      </el-form-item>
      <el-form-item label="结束时间">
        <el-date-picker v-model="form.endsAt" type="datetime" style="width: 100%" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="submitting" @click="submit">创建秒杀活动</el-button>
      </el-form-item>
    </el-form>

    <el-alert
      v-if="created"
      :title="`活动创建成功：${created.campaignId}（秒杀价 ${formatFen(created.seckillPriceFen)}，配额 ${created.totalQuota}）`"
      type="success"
      show-icon
      style="margin-top: 12px"
    />
  </el-card>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { seckillApi } from '@/api'
import { formatFen, yuanToFen } from '@/utils/format'
import type { SeckillCampaignView } from '@/types/domain'

const now = new Date()
const tomorrow = new Date(now.getTime() + 24 * 3600 * 1000)

const form = reactive({
  campaignId: '',
  skuId: '',
  priceYuan: '',
  totalQuota: 50,
  maxPerUser: 2,
  startsAt: now,
  endsAt: tomorrow
})

const submitting = ref(false)
const created = ref<SeckillCampaignView | null>(null)

async function submit() {
  const seckillPriceFen = yuanToFen(form.priceYuan)
  if (!form.skuId.trim() || seckillPriceFen === null || seckillPriceFen < 0 || !form.startsAt || !form.endsAt) {
    ElMessage.warning('请完整填写 SKU ID、秒杀价和起止时间')
    return
  }
  submitting.value = true
  try {
    created.value = await seckillApi.createCampaign({
      campaignId: form.campaignId.trim() || undefined,
      skuId: form.skuId.trim(),
      seckillPriceFen,
      totalQuota: form.totalQuota,
      maxPerUser: form.maxPerUser,
      startsAt: form.startsAt.toISOString(),
      endsAt: form.endsAt.toISOString()
    })
    ElMessage.success('秒杀活动已创建')
  } finally {
    submitting.value = false
  }
}
</script>
