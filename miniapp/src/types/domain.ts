export interface CategoryItem {
  categoryId: string
  name: string
  sort: number
}

export interface ProductSummary {
  productId: string
  name: string
  imageUrl: string
  minPriceFen: number | null
  priceHidden?: boolean
  status: string
}

export interface ProductPage {
  items: ProductSummary[]
  page: number
  size: number
  total: number
}

export interface SkuItem {
  skuId: string
  productId: string
  skuCode: string
  specName: string
  weightGram: number
  priceFen: number | null
  priceHidden?: boolean
  enabled: boolean
  estimatedStock: number | null
  version: number
}

export interface ProductDetail {
  productId: string
  categoryId: string
  name: string
  brand: string
  glutenType: 'HIGH' | 'MEDIUM' | 'LOW' | string
  usageText: string
  ingredients: string
  storage: string
  shelfLifeDays: number
  imageUrl: string
  status: string
  version: number
  skus: SkuItem[]
  customerTier?: string | null
}

export interface CartItem {
  skuId: string
  quantity: number
  productName: string | null
  specName: string | null
  priceFen: number | null
  weightGram: number | null
  availableForSale: boolean
  productInfoState: string
}

export interface CartAdjustment {
  skuId: string
  quantity: number
  requestId: string
}

export interface AddressVO {
  addressId: string
  receiver: string
  phone: string
  regionCode: string
  detail: string
  isDefault: boolean
}

export interface AddressInput {
  receiver: string
  phone: string
  regionCode: string
  detail: string
  isDefault: boolean
}

export interface QuoteLine {
  skuId: string
  productName: string
  specName: string
  unitPriceFen: number
  quantity: number
  weightGram: number
  lineAmountFen: number
}

export interface CheckoutQuote {
  quoteId: string
  quoteVersion: string
  currency: string
  items: QuoteLine[]
  goodsAmountFen: number
  freightAmountFen: number
  payableAmountFen: number
  totalWeightGram: number
  freightRuleVersion: string
  expiresAt: string
}

export interface OrderAddress {
  receiver: string
  phone: string
  regionCode: string
  detail: string
}

export interface BatchAllocation {
  skuId: string
  batchId: string
  batchNo: string
  quantity: number
  expiresOn: string
  qualityStatus: string
}

export interface OrderShipment {
  carrierCode: string
  trackingNo: string
  shippedAt: string
  allocations: BatchAllocation[]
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
  items: QuoteLine[]
  address: OrderAddress
  createdAt: string
  expiresAt: string | null
  paidAt: string | null
  paymentNo: string | null
  shipment: OrderShipment | null
  failureCode: string | null
  exceptionCode: string | null
}

export interface OrderPage {
  items: OrderView[]
  nextCursor: string | null
  hasMore: boolean
}

export interface OrderCancellation {
  cancellationNo: string
  orderNo: string
  status: string
  reason: string | null
  requestedAt: string
  completedAt: string | null
  failureCode: string | null
  orderUri: string
}

export interface OrderReceipt {
  orderNo: string
  received: boolean
  receivedAt: string
}

export interface PaymentSession {
  paymentNo: string
  orderNo: string
  provider: string
  status: string
  amountFen: number
  currency: string
  expiresAt: string
  clientParams: {
    mockPaymentNo?: string | null
    timeStamp?: string | null
    nonceStr?: string | null
    package?: string | null
    signType?: string | null
    paySign?: string | null
    bankNote?: string | null
  } | null
}

export interface UserVO {
  userId: string
  username: string
  roles: string[]
}
