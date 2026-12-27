import { request } from '@/utils/request'
import { createIdempotencyKey } from '@/utils/format'
import type { AuthMe, AuthTokens } from '@/types/api'
import type {
  AdminProductDetail,
  AdminProductPage,
  AdminUserItem,
  AdminUserPage,
  CategoryItem,
  CustomerTier,
  DashboardSummary,
  OrderPage,
  OrderView,
  SeckillCampaignView,
  SkuStockSummary,
  StockBatchView
} from '@/types/domain'

export const authApi = {
  login(username: string, password: string) {
    return request<AuthTokens>('/api/auth/login', {
      method: 'POST',
      auth: false,
      body: { username, password }
    })
  },
  me() {
    return request<AuthMe>('/api/v1/auth/me', { silent: true })
  },
  logout(refreshToken: string) {
    return request<void>('/api/auth/logout', {
      method: 'POST',
      auth: false,
      silent: true,
      body: { refreshToken }
    })
  }
}

export const dashboardApi = {
  summary() {
    return request<DashboardSummary>('/api/v1/admin/dashboard/summary')
  }
}

export const orderApi = {
  list(params: { status?: string; orderNo?: string; cursor?: string; size?: number }) {
    return request<OrderPage>('/api/v1/admin/orders', { params })
  },
  detail(orderNo: string) {
    return request<OrderView>(`/api/v1/admin/orders/${encodeURIComponent(orderNo)}`)
  },
  confirmOfflinePayment(orderNo: string, referenceNo: string) {
    return request<unknown>(`/api/v1/admin/orders/${encodeURIComponent(orderNo)}/offline-payment-confirm`, {
      method: 'POST',
      body: { referenceNo }
    })
  },
  ship(orderNo: string, carrierCode: string, trackingNo: string, key?: string) {
    return request<OrderView>(`/api/v1/admin/orders/${encodeURIComponent(orderNo)}/shipment`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key || createIdempotencyKey('ship') },
      body: { carrierCode, trackingNo }
    })
  }
}

export const productApi = {
  listCategories() {
    return request<CategoryItem[]>('/api/v1/categories')
  },
  createCategory(body: { name: string; sort: number; enabled: boolean }) {
    return request<CategoryItem>('/api/v1/admin/categories', { method: 'POST', body })
  },
  listProducts(params: { categoryId?: string; status?: string; keyword?: string; page?: number; size?: number }) {
    return request<AdminProductPage>('/api/v1/admin/products', { params })
  },
  detailProduct(productId: string) {
    return request<AdminProductDetail>(`/api/v1/admin/products/${encodeURIComponent(productId)}`)
  },
  createProduct(body: {
    categoryId: string
    name: string
    brand: string
    glutenType: 'HIGH' | 'MEDIUM' | 'LOW'
    usageText: string
    ingredients: string
    storage: string
    shelfLifeDays: number
    imageUrl: string
  }) {
    return request<AdminProductDetail>('/api/v1/admin/products', { method: 'POST', body })
  },
  changeSaleStatus(productId: string, status: 'ON_SALE' | 'OFF_SHELF', expectedVersion: number) {
    return request<AdminProductDetail>(`/api/v1/admin/products/${encodeURIComponent(productId)}/sale-status`, {
      method: 'PUT',
      body: { status, expectedVersion }
    })
  },
  createSku(body: {
    productId: string
    skuCode: string
    specName: string
    weightGram: number
    priceFen: number
    enabled: boolean
  }) {
    return request<unknown>('/api/v1/admin/skus', { method: 'POST', body })
  },
  updateTierPrices(skuId: string, prices: Record<string, number | null>) {
    return request<Record<string, number>>(`/api/v1/admin/skus/${encodeURIComponent(skuId)}/tier-prices`, {
      method: 'PUT',
      body: { prices }
    })
  }
}

export const inventoryApi = {
  listSkus(skuId?: string) {
    return request<SkuStockSummary[]>('/api/v1/admin/inventory/skus', { params: { skuId } })
  },
  listBatches(params: { skuId?: string; qualityStatus?: string; expiringWithinDays?: number; expiredOnly?: boolean }) {
    return request<StockBatchView[]>('/api/v1/admin/inventory/batches', { params })
  },
  inboundBatch(
    body: {
      skuId: string
      warehouseId: string
      batchNo: string
      manufacturedOn: string
      expiresOn: string
      quantity: number
    },
    key?: string
  ) {
    return request<unknown>('/api/v1/admin/inventory/batches', {
      method: 'POST',
      headers: { 'Idempotency-Key': key || createIdempotencyKey('batch') },
      body
    })
  }
}

export const userApi = {
  list(params: { keyword?: string; tier?: string; page?: number; size?: number }) {
    return request<AdminUserPage>('/api/v1/admin/users', { params })
  },
  updateTier(userId: string, customerTier: CustomerTier) {
    return request<AdminUserItem>(`/api/v1/admin/users/${encodeURIComponent(userId)}/tier`, {
      method: 'PUT',
      body: { customerTier }
    })
  }
}

export const seckillApi = {
  createCampaign(body: {
    campaignId?: string
    skuId: string
    seckillPriceFen: number
    totalQuota: number
    maxPerUser: number
    startsAt: string
    endsAt: string
  }) {
    return request<SeckillCampaignView>('/api/v1/admin/seckill/campaigns', {
      method: 'POST',
      body
    })
  }
}
