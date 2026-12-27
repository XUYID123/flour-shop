<template>
  <div>
    <el-card shadow="never">
      <div class="filter-bar">
        <el-select v-model="filters.categoryId" clearable placeholder="全部分类" style="width: 160px" @change="search">
          <el-option v-for="cat in categories" :key="cat.categoryId" :label="cat.name" :value="cat.categoryId" />
        </el-select>
        <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 140px" @change="search">
          <el-option label="已上架" value="ON_SALE" />
          <el-option label="已下架" value="OFF_SHELF" />
        </el-select>
        <el-input v-model="filters.keyword" clearable placeholder="搜索商品名/品牌" style="width: 220px" @keyup.enter="search" />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="catDialog.visible = true">新建分类</el-button>
        <el-button type="success" @click="openCreateSpu">新建商品 SPU</el-button>
      </div>

      <el-table v-loading="loading" :data="products" border stripe style="width: 100%">
        <el-table-column prop="productId" label="ID" width="80" />
        <el-table-column prop="name" label="商品名称" min-width="200" />
        <el-table-column prop="categoryName" label="分类" width="130" />
        <el-table-column prop="brand" label="品牌" width="110" />
        <el-table-column label="筋度" width="90">
          <template #default="{ row }">{{ formatGluten(row.glutenType) }}</template>
        </el-table-column>
        <el-table-column prop="skuCount" label="SKU数" width="80" />
        <el-table-column label="基础最低价" width="110">
          <template #default="{ row }">{{ formatFen(row.minPriceFen) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ON_SALE' ? 'success' : 'info'">
              {{ row.status === 'ON_SALE' ? '已上架' : '已下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="version" label="版本" width="70" />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openSkuDrawer(row.productId)">SKU / 等级价</el-button>
            <el-button
              link
              :type="row.status === 'ON_SALE' ? 'danger' : 'success'"
              @click="toggleSaleStatus(row)"
            >
              {{ row.status === 'ON_SALE' ? '下架' : '上架' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="pageSize"
          :current-page="page"
          @current-change="(p: number) => { page = p; fetchProducts() }"
        />
      </div>
    </el-card>

    <!-- 新建分类 -->
    <el-dialog v-model="catDialog.visible" title="新建商品分类" width="420px">
      <el-form label-position="top">
        <el-form-item label="分类名称">
          <el-input v-model="catDialog.name" maxlength="50" placeholder="如 高筋面包粉" />
        </el-form-item>
        <el-form-item label="排序（越小越靠前）">
          <el-input-number v-model="catDialog.sort" :min="0" :max="10000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="catDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="catDialog.submitting" @click="submitCategory">创建</el-button>
      </template>
    </el-dialog>

    <!-- 新建 SPU -->
    <el-dialog v-model="spuDialog.visible" title="新建商品 SPU" width="560px">
      <el-form label-width="110px">
        <el-form-item label="所属分类">
          <el-select v-model="spuDialog.categoryId" style="width: 100%">
            <el-option v-for="cat in categories" :key="cat.categoryId" :label="cat.name" :value="cat.categoryId" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品名称">
          <el-input v-model="spuDialog.name" maxlength="100" />
        </el-form-item>
        <el-form-item label="品牌">
          <el-input v-model="spuDialog.brand" maxlength="50" />
        </el-form-item>
        <el-form-item label="筋度类型">
          <el-select v-model="spuDialog.glutenType" style="width: 100%">
            <el-option label="高筋粉 (HIGH)" value="HIGH" />
            <el-option label="中筋粉 (MEDIUM)" value="MEDIUM" />
            <el-option label="低筋粉 (LOW)" value="LOW" />
          </el-select>
        </el-form-item>
        <el-form-item label="保质期（天）">
          <el-input-number v-model="spuDialog.shelfLifeDays" :min="1" :max="1095" />
        </el-form-item>
        <el-form-item label="用途说明">
          <el-input v-model="spuDialog.usageText" maxlength="200" />
        </el-form-item>
        <el-form-item label="配料表">
          <el-input v-model="spuDialog.ingredients" maxlength="500" />
        </el-form-item>
        <el-form-item label="贮存条件">
          <el-input v-model="spuDialog.storage" maxlength="500" />
        </el-form-item>
        <el-form-item label="主图 HTTPS">
          <el-input v-model="spuDialog.imageUrl" placeholder="https://cdn.example.com/flour.jpg" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="spuDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="spuDialog.submitting" @click="submitSpu">创建</el-button>
      </template>
    </el-dialog>

    <!-- SKU 与批发等级价管理抽屉 -->
    <el-drawer v-model="skuDrawer.visible" :title="skuDrawer.product ? `SKU管理 · ${skuDrawer.product.name}` : 'SKU管理'" size="760px">
      <template v-if="skuDrawer.product">
        <div class="drawer-bar">
          <el-button type="success" size="small" @click="openCreateSku">新增 SKU 规格</el-button>
        </div>

        <el-table :data="skuDrawer.product.skus" border size="small">
          <el-table-column prop="skuId" label="SKU ID" width="80" />
          <el-table-column prop="skuCode" label="编码" width="130" />
          <el-table-column prop="specName" label="规格" width="100" />
          <el-table-column label="净重" width="85">
            <template #default="{ row }">{{ formatWeight(row.weightGram) }}</template>
          </el-table-column>
          <el-table-column label="基础价" width="90">
            <template #default="{ row }">{{ formatFen(row.priceFen) }}</template>
          </el-table-column>
          <el-table-column label="VIP价" width="90">
            <template #default="{ row }">{{ row.tierPrices?.VIP ? formatFen(row.tierPrices.VIP) : '沿用基础' }}</template>
          </el-table-column>
          <el-table-column label="二批价" width="90">
            <template #default="{ row }">
              {{ row.tierPrices?.WHOLESALE ? formatFen(row.tierPrices.WHOLESALE) : '沿用基础' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openTierPriceDialog(row)">调等级价</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-drawer>

    <!-- 新增 SKU -->
    <el-dialog v-model="skuDialog.visible" title="新增 SKU 规格" width="460px">
      <el-form label-width="110px">
        <el-form-item label="SKU 编码">
          <el-input v-model="skuDialog.skuCode" placeholder="如 FLOUR-25KG-01" />
        </el-form-item>
        <el-form-item label="规格名称">
          <el-input v-model="skuDialog.specName" placeholder="如 25kg/袋" />
        </el-form-item>
        <el-form-item label="单袋净重(克)">
          <el-input-number v-model="skuDialog.weightGram" :min="100" :max="50000" :step="500" />
        </el-form-item>
        <el-form-item label="基础售价(元)">
          <el-input v-model="skuDialog.priceYuan" placeholder="如 95.00" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="skuDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="skuDialog.submitting" @click="submitSku">创建</el-button>
      </template>
    </el-dialog>

    <!-- 批发等级价配置 -->
    <el-dialog v-model="tierDialog.visible" title="配置客户等级专属价" width="460px">
      <p style="font-size: 13px; color: #7a6f63; margin-top: 0">
        SKU：<strong>{{ tierDialog.specName }}</strong>（基础价 {{ formatFen(tierDialog.basePriceFen) }}）<br />
        留空表示清除该等级专属价，结算时自动沿用基础价。保存后自动清除全等级 Redis 缓存。
      </p>
      <el-form label-width="120px">
        <el-form-item label="散客价 RETAIL(元)">
          <el-input v-model="tierDialog.retailYuan" clearable placeholder="留空沿用基础价" />
        </el-form-item>
        <el-form-item label="老客户 VIP(元)">
          <el-input v-model="tierDialog.vipYuan" clearable placeholder="留空沿用基础价" />
        </el-form-item>
        <el-form-item label="二批 WHOLESALE(元)">
          <el-input v-model="tierDialog.wholesaleYuan" clearable placeholder="留空沿用基础价" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="tierDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="tierDialog.submitting" @click="submitTierPrices">保存并失效缓存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { productApi } from '@/api'
import { fenToYuanInput, formatFen, formatGluten, formatWeight, yuanToFen } from '@/utils/format'
import type { AdminProductDetail, AdminProductSummary, AdminSkuItem, CategoryItem } from '@/types/domain'

const categories = ref<CategoryItem[]>([])
const products = ref<AdminProductSummary[]>([])
const loading = ref(false)
const page = ref(1)
const pageSize = 20
const total = ref(0)

const filters = reactive({
  categoryId: '',
  status: '',
  keyword: ''
})

const catDialog = reactive({ visible: false, name: '', sort: 10, submitting: false })
const spuDialog = reactive({
  visible: false,
  categoryId: '',
  name: '',
  brand: '',
  glutenType: 'HIGH' as 'HIGH' | 'MEDIUM' | 'LOW',
  shelfLifeDays: 180,
  usageText: '面包烘焙',
  ingredients: '小麦粉',
  storage: '阴凉干燥通风处保存',
  imageUrl: 'https://cdn.example.com/flour.jpg',
  submitting: false
})

const skuDrawer = reactive<{ visible: boolean; product: AdminProductDetail | null }>({
  visible: false,
  product: null
})

const skuDialog = reactive({
  visible: false,
  skuCode: '',
  specName: '',
  weightGram: 25000,
  priceYuan: '',
  submitting: false
})

const tierDialog = reactive({
  visible: false,
  skuId: '',
  specName: '',
  basePriceFen: 0,
  retailYuan: '',
  vipYuan: '',
  wholesaleYuan: '',
  submitting: false
})

async function fetchCategories() {
  categories.value = await productApi.listCategories()
}

async function fetchProducts() {
  loading.value = true
  try {
    const res = await productApi.listProducts({
      categoryId: filters.categoryId || undefined,
      status: filters.status || undefined,
      keyword: filters.keyword.trim() || undefined,
      page: page.value,
      size: pageSize
    })
    products.value = res.items
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  fetchProducts()
}

async function submitCategory() {
  if (!catDialog.name.trim()) {
    ElMessage.warning('请输入分类名称')
    return
  }
  catDialog.submitting = true
  try {
    await productApi.createCategory({ name: catDialog.name.trim(), sort: catDialog.sort, enabled: true })
    ElMessage.success('分类已创建')
    catDialog.visible = false
    catDialog.name = ''
    await fetchCategories()
  } finally {
    catDialog.submitting = false
  }
}

function openCreateSpu() {
  spuDialog.categoryId = categories.value[0]?.categoryId || ''
  spuDialog.name = ''
  spuDialog.brand = ''
  spuDialog.visible = true
}

async function submitSpu() {
  if (!spuDialog.categoryId || !spuDialog.name.trim() || !spuDialog.brand.trim()) {
    ElMessage.warning('请完整填写分类、商品名称和品牌')
    return
  }
  spuDialog.submitting = true
  try {
    await productApi.createProduct({
      categoryId: spuDialog.categoryId,
      name: spuDialog.name.trim(),
      brand: spuDialog.brand.trim(),
      glutenType: spuDialog.glutenType,
      shelfLifeDays: spuDialog.shelfLifeDays,
      usageText: spuDialog.usageText.trim(),
      ingredients: spuDialog.ingredients.trim(),
      storage: spuDialog.storage.trim(),
      imageUrl: spuDialog.imageUrl.trim()
    })
    ElMessage.success('商品 SPU 已创建（初始为已下架，需先添加启用 SKU 后再上架）')
    spuDialog.visible = false
    await fetchProducts()
  } finally {
    spuDialog.submitting = false
  }
}

async function toggleSaleStatus(row: AdminProductSummary) {
  const target = row.status === 'ON_SALE' ? 'OFF_SHELF' : 'ON_SALE'
  const label = target === 'ON_SALE' ? '上架' : '下架'
  await ElMessageBox.confirm(`确认将「${row.name}」${label}吗？（版本 v${row.version}）`, `${label}确认`, {
    type: target === 'ON_SALE' ? 'success' : 'warning'
  })
  await productApi.changeSaleStatus(row.productId, target, row.version)
  ElMessage.success(`已${label}`)
  await fetchProducts()
}

async function openSkuDrawer(productId: string) {
  skuDrawer.product = await productApi.detailProduct(productId)
  skuDrawer.visible = true
}

function openCreateSku() {
  skuDialog.skuCode = ''
  skuDialog.specName = ''
  skuDialog.weightGram = 25000
  skuDialog.priceYuan = ''
  skuDialog.visible = true
}

async function submitSku() {
  if (!skuDrawer.product) return
  const priceFen = yuanToFen(skuDialog.priceYuan)
  if (!skuDialog.skuCode.trim() || !skuDialog.specName.trim() || priceFen === null || priceFen <= 0) {
    ElMessage.warning('请填写合法的 SKU 编码、规格名称和售价（最多两位小数）')
    return
  }
  skuDialog.submitting = true
  try {
    await productApi.createSku({
      productId: skuDrawer.product.productId,
      skuCode: skuDialog.skuCode.trim(),
      specName: skuDialog.specName.trim(),
      weightGram: skuDialog.weightGram,
      priceFen,
      enabled: true
    })
    ElMessage.success('SKU 已添加')
    skuDialog.visible = false
    skuDrawer.product = await productApi.detailProduct(skuDrawer.product.productId)
    await fetchProducts()
  } finally {
    skuDialog.submitting = false
  }
}

function openTierPriceDialog(sku: AdminSkuItem) {
  tierDialog.skuId = sku.skuId
  tierDialog.specName = `${sku.specName} (${sku.skuCode})`
  tierDialog.basePriceFen = sku.priceFen
  tierDialog.retailYuan = fenToYuanInput(sku.tierPrices?.RETAIL)
  tierDialog.vipYuan = fenToYuanInput(sku.tierPrices?.VIP)
  tierDialog.wholesaleYuan = fenToYuanInput(sku.tierPrices?.WHOLESALE)
  tierDialog.visible = true
}

async function submitTierPrices() {
  const prices: Record<string, number | null> = {}
  const map: [string, string][] = [
    ['RETAIL', tierDialog.retailYuan],
    ['VIP', tierDialog.vipYuan],
    ['WHOLESALE', tierDialog.wholesaleYuan]
  ]
  for (const [tier, raw] of map) {
    if (!raw.trim()) {
      prices[tier] = null
    } else {
      const fen = yuanToFen(raw)
      if (fen === null || fen <= 0) {
        ElMessage.warning(`${tier} 价格格式无效（请输入正数，最多两位小数）`)
        return
      }
      prices[tier] = fen
    }
  }
  tierDialog.submitting = true
  try {
    await productApi.updateTierPrices(tierDialog.skuId, prices)
    ElMessage.success('等级价已更新并登记缓存失效')
    tierDialog.visible = false
    if (skuDrawer.product) {
      skuDrawer.product = await productApi.detailProduct(skuDrawer.product.productId)
    }
  } finally {
    tierDialog.submitting = false
  }
}

onMounted(async () => {
  await fetchCategories()
  await fetchProducts()
})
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

.drawer-bar {
  margin-bottom: 12px;
}
</style>
