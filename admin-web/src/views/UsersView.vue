<template>
  <el-card shadow="never">
    <div class="filter-bar">
      <el-input v-model="filters.keyword" clearable placeholder="搜索用户名 / 昵称 / 手机号" style="width: 240px" @keyup.enter="search" />
      <el-select v-model="filters.tier" clearable placeholder="全部客户等级" style="width: 170px" @change="search">
        <el-option label="散客 (RETAIL)" value="RETAIL" />
        <el-option label="老客户 (VIP)" value="VIP" />
        <el-option label="二批商 (WHOLESALE)" value="WHOLESALE" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
    </div>

    <el-table v-loading="loading" :data="users" border stripe>
      <el-table-column prop="userId" label="ID" width="90" />
      <el-table-column prop="username" label="用户名" min-width="150" />
      <el-table-column prop="nickname" label="昵称" width="140">
        <template #default="{ row }">{{ row.nickname || '-' }}</template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" width="130">
        <template #default="{ row }">{{ row.phone || '-' }}</template>
      </el-table-column>
      <el-table-column label="角色" width="130">
        <template #default="{ row }">
          <el-tag v-for="r in row.roles" :key="r" size="small" :type="r === 'ADMIN' ? 'warning' : 'info'" style="margin-right: 4px">
            {{ r }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="当前等级" width="160">
        <template #default="{ row }">
          <el-tag :type="row.customerTier === 'WHOLESALE' ? 'danger' : row.customerTier === 'VIP' ? 'warning' : 'info'">
            {{ formatTier(row.customerTier) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="调整客户等级（实时生效）" width="210">
        <template #default="{ row }">
          <el-select
            :model-value="row.customerTier"
            size="small"
            style="width: 170px"
            @change="(val: CustomerTier) => changeTier(row, val)"
          >
            <el-option label="散客 (RETAIL)" value="RETAIL" />
            <el-option label="老客户 (VIP)" value="VIP" />
            <el-option label="二批商 (WHOLESALE)" value="WHOLESALE" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="注册时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        background
        layout="total, prev, pager, next"
        :total="total"
        :page-size="pageSize"
        :current-page="page"
        @current-change="(p: number) => { page = p; fetchList() }"
      />
    </div>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { userApi } from '@/api'
import { formatDateTime, formatTier } from '@/utils/format'
import type { AdminUserItem, CustomerTier } from '@/types/domain'

const users = ref<AdminUserItem[]>([])
const loading = ref(false)
const page = ref(1)
const pageSize = 20
const total = ref(0)

const filters = reactive({ keyword: '', tier: '' })

async function fetchList() {
  loading.value = true
  try {
    const res = await userApi.list({
      keyword: filters.keyword.trim() || undefined,
      tier: filters.tier || undefined,
      page: page.value,
      size: pageSize
    })
    users.value = res.items
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  fetchList()
}

async function changeTier(row: AdminUserItem, nextTier: CustomerTier) {
  if (row.customerTier === nextTier) return
  await userApi.updateTier(row.userId, nextTier)
  row.customerTier = nextTier
  ElMessage.success(`已将 ${row.username} 调整为 ${formatTier(nextTier)}`)
}

onMounted(fetchList)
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
  margin-top: 16px;
}
</style>
