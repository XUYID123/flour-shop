<template>
  <view class="home">
    <view class="header">
      <view class="search-box">
        <input
          v-model="keyword"
          class="search-input"
          placeholder="搜索面粉名称或品牌（如高筋粉）"
          confirm-type="search"
          @confirm="reload"
        />
        <text class="search-btn" @tap="reload">搜索</text>
      </view>
      <view class="auth-chip" @tap="onAuthTap">
        <text class="auth-text">{{ authStore.isLoggedIn ? authStore.user?.username : '登录/注册' }}</text>
      </view>
    </view>

    <scroll-view class="category-bar" scroll-x>
      <view
        class="cat-chip"
        :class="{ active: activeCategoryId === '' }"
        @tap="selectCategory('')"
      >
        全部
      </view>
      <view
        v-for="cat in categories"
        :key="cat.categoryId"
        class="cat-chip"
        :class="{ active: activeCategoryId === cat.categoryId }"
        @tap="selectCategory(cat.categoryId)"
      >
        {{ cat.name }}
      </view>
    </scroll-view>

    <view class="sort-bar">
      <text class="sort-item" :class="{ active: sort === 'DEFAULT' }" @tap="selectSort('DEFAULT')">综合</text>
      <text class="sort-item" :class="{ active: sort === 'PRICE_ASC' }" @tap="selectSort('PRICE_ASC')">价格升序</text>
      <text class="sort-item" :class="{ active: sort === 'PRICE_DESC' }" @tap="selectSort('PRICE_DESC')">价格降序</text>
      <text class="total-text">共 {{ total }} 款</text>
    </view>

    <view v-if="loading && products.length === 0" class="empty">正在加载面粉目录...</view>
    <view v-else-if="products.length === 0" class="empty">暂无符合条件的商品</view>

    <view v-else class="grid">
      <view
        v-for="item in products"
        :key="item.productId"
        class="product-card"
        @tap="goDetail(item.productId)"
      >
        <image class="cover" :src="item.imageUrl" mode="aspectFill" />
        <view class="info">
          <text class="name">{{ item.name }}</text>
          <text class="price" :class="{ hidden: item.priceHidden || item.minPriceFen === null }">
            {{ formatFen(item.minPriceFen, item.priceHidden) }}
            <text v-if="!item.priceHidden && item.minPriceFen !== null" class="unit">起</text>
          </text>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="load-more" @tap="loadMore">
      <text>{{ loading ? '加载中...' : '加载更多' }}</text>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { listCategories, listProducts } from '@/api/product'
import { useAuthStore } from '@/stores/auth'
import { formatFen } from '@/utils/format'
import type { CategoryItem, ProductSummary } from '@/types/domain'

const authStore = useAuthStore()
const categories = ref<CategoryItem[]>([])
const products = ref<ProductSummary[]>([])
const activeCategoryId = ref('')
const keyword = ref('')
const sort = ref<'DEFAULT' | 'PRICE_ASC' | 'PRICE_DESC'>('DEFAULT')
const page = ref(1)
const pageSize = 10
const total = ref(0)
const loading = ref(false)

const hasMore = computed(() => products.value.length < total.value)

async function fetchCategories() {
  try {
    categories.value = await listCategories()
  } catch {
    // 保持空列表
  }
}

async function fetchProducts(reset: boolean) {
  if (loading.value) {
    return
  }
  loading.value = true
  try {
    const nextPage = reset ? 1 : page.value + 1
    const res = await listProducts({
      categoryId: activeCategoryId.value || undefined,
      keyword: keyword.value.trim() || undefined,
      sort: sort.value,
      page: nextPage,
      size: pageSize
    })
    page.value = res.page
    total.value = res.total
    products.value = reset ? res.items : products.value.concat(res.items)
  } finally {
    loading.value = false
    uni.stopPullDownRefresh()
  }
}

function reload() {
  fetchProducts(true)
}

function selectCategory(categoryId: string) {
  if (activeCategoryId.value === categoryId) {
    return
  }
  activeCategoryId.value = categoryId
  fetchProducts(true)
}

function selectSort(next: 'DEFAULT' | 'PRICE_ASC' | 'PRICE_DESC') {
  if (sort.value === next) {
    return
  }
  sort.value = next
  fetchProducts(true)
}

function loadMore() {
  if (hasMore.value && !loading.value) {
    fetchProducts(false)
  }
}

function goDetail(productId: string) {
  uni.navigateTo({ url: `/pages/product/detail?id=${encodeURIComponent(productId)}` })
}

function onAuthTap() {
  if (authStore.isLoggedIn) {
    uni.showActionSheet({
      itemList: ['收货地址管理', '退出登录'],
      success: async (res) => {
        if (res.tapIndex === 0) {
          uni.navigateTo({ url: '/pages/address/list' })
        } else if (res.tapIndex === 1) {
          await authStore.logout()
          fetchProducts(true)
        }
      }
    })
    return
  }
  uni.navigateTo({ url: '/pages/login/index' })
}

onLoad(() => {
  authStore.syncFromStorage()
  fetchCategories()
  fetchProducts(true)
})

onShow(() => {
  authStore.syncFromStorage()
})

onPullDownRefresh(() => {
  fetchCategories()
  fetchProducts(true)
})
</script>

<style lang="scss" scoped>
.home {
  min-height: 100vh;
  padding: 20rpx 24rpx 40rpx;
}

.header {
  display: flex;
  align-items: center;
  gap: 16rpx;
}

.search-box {
  flex: 1;
  display: flex;
  align-items: center;
  background: $color-surface;
  border: 1rpx solid $color-border;
  border-radius: 36rpx;
  padding: 0 20rpx;
  height: 72rpx;
}

.search-input {
  flex: 1;
  font-size: 26rpx;
}

.search-btn {
  font-size: 26rpx;
  color: $color-primary-dark;
  font-weight: 600;
  padding-left: 12rpx;
}

.auth-chip {
  padding: 0 20rpx;
  height: 72rpx;
  line-height: 72rpx;
  border-radius: 36rpx;
  background: #f0e6d6;
  max-width: 180rpx;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.auth-text {
  font-size: 24rpx;
  color: $color-primary-dark;
  font-weight: 600;
}

.category-bar {
  margin-top: 20rpx;
  white-space: nowrap;
}

.cat-chip {
  display: inline-block;
  margin-right: 14rpx;
  padding: 10rpx 24rpx;
  border-radius: 28rpx;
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

.sort-bar {
  display: flex;
  align-items: center;
  gap: 28rpx;
  margin: 20rpx 4rpx;
}

.sort-item {
  font-size: 24rpx;
  color: $color-text-muted;

  &.active {
    color: $color-primary-dark;
    font-weight: 700;
  }
}

.total-text {
  margin-left: auto;
  font-size: 22rpx;
  color: $color-text-muted;
}

.grid {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 18rpx;
}

.product-card {
  width: calc(50% - 9rpx);
  background: $color-surface;
  border-radius: 18rpx;
  overflow: hidden;
  border: 1rpx solid $color-border;
}

.cover {
  width: 100%;
  height: 260rpx;
  background: #ede6da;
}

.info {
  padding: 18rpx;
}

.name {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 28rpx;
  font-weight: 600;
  min-height: 80rpx;
}

.price {
  display: block;
  margin-top: 10rpx;
  font-size: 32rpx;
  font-weight: 700;
  color: $color-danger;

  &.hidden {
    font-size: 24rpx;
    color: $color-primary-dark;
  }
}

.unit {
  font-size: 22rpx;
  font-weight: 400;
  margin-left: 4rpx;
}

.empty,
.load-more {
  text-align: center;
  padding: 40rpx 0;
  color: $color-text-muted;
  font-size: 26rpx;
}
</style>
