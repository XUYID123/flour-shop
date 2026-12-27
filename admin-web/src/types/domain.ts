export type CustomerTier = 'RETAIL' | 'VIP' | 'WHOLESALE'

export interface DashboardSummary {
  awaitingOfflineConfirmCount: number
  pendingShipmentCount: number
  unpaidCount: number
  expiringBatchCount30d: number
  onSaleProductCount: number
  todayPaidOrderCount: number
  todayPaidAmountFen: number
  monthPaidOrderCount: number
  monthPaidAmountFen: number
}

export interface CategoryItem {
  categoryId: string
  name: string
  sort: number
}

export interface AdminProductSummary {
  productId: string
  categoryId: string
  categoryName: string
  name: string
  brand: string
  glutenType: 'HIGH' | 'MEDIUM' | 'LOW' | string
  shelfLifeDays: number
  imageUrl: string
  status: 'ON_SALE' | 'OFF_SHELF' | string
  version: number
  skuCount: number
  minPriceFen: number | null
  updatedAt: string | null
}

export interface AdminProductPage {
  items: AdminProductSummary[]
  page: number
  size: number
  total: number
}

export interface AdminSkuItem {
  skuId: string
  productId: string
  skuCode: string
  specName: string
  weightGram: number
  priceFen: number
  enabled: boolean
  version: number
  tierPrices: Record<string, number>
}

export interface AdminProductDetail {
  productId: string
  categoryId: string
  categoryName: string
  name: string
  brand: string
  glutenType: string
  usageText: string
  ingredients: string
  storage: string
  shelfLifeDays: number
  imageUrl: string
  status: string
  version: number
  updatedAt: string | null
  skus: AdminSkuItem[]
}

export interface SkuStockSummary {
  skuId: string
  warehouseId: string
  available: number
  reserved: number
  committed: number
  unavailable: number
  version: number
  updatedAt: string | null
}

export interface StockBatchView {
  batchId: string
  skuId: string
  warehouseId: string
  batchNo: string
  manufacturedOn: string
  expiresOn: string
  daysToExpire: number
  qualityStatus: 'SELLABLE' | 'BLOCKED' | string
  initialQuantity: number
  available: number
  reserved: number
  committed: number
  unavailable: number
  version: number
}

export interface OrderLine {
  skuId: string
  productName: string
  specName: string
  unitPriceFen: number
  quantity: number
  weightGram: number
  lineAmountFen: number
}

export interface BatchAllocation {
  skuId: string
  batchId: string
  batchNo: string
  quantity: number
  expiresOn: string
  qualityStatus: string
}

export interface OrderView {
  orderNo: string
  orderStatus: string
  inventoryStatus: string
  paymentStatus: string
  currency: string
  goodsAmountFen: number
  freightAmountFen: number
  payableAmountFen: number
  totalWeightGram: number
  items: OrderLine[]
  address: {
    receiver: string
    phone: string
    regionCode: string
    detail: string
  }
  createdAt: string
  expiresAt: string | null
  paidAt: string | null
  paymentNo: string | null
  shipment: {
    carrierCode: string
    trackingNo: string
    shippedAt: string
    allocations: BatchAllocation[]
  } | null
  failureCode: string | null
  exceptionCode: string | null
  allocation?: {
    orderNo: string
    reservationState: string
    shippable: boolean
    allocations: BatchAllocation[]
  } | null
}

export interface OrderPage {
  items: OrderView[]
  nextCursor: string | null
  hasMore: boolean
}

export interface AdminUserItem {
  userId: string
  username: string
  nickname: string | null
  phone: string | null
  status: string
  customerTier: CustomerTier
  roles: string[]
  createdAt: string | null
}

export interface AdminUserPage {
  items: AdminUserItem[]
  page: number
  size: number
  total: number
}

export interface SeckillCampaignView {
  campaignId: string
  skuId: string
  seckillPriceFen: number
  totalQuota: number
  maxPerUser: number
  startsAt: string
  endsAt: string
  status: string
}
