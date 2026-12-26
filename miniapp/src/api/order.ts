import { request } from '@/utils/request'
import { createIdempotencyKey } from '@/utils/trace'
import type { CheckoutQuote, OrderCancellation, OrderPage, OrderReceipt, OrderView } from '@/types/domain'

export interface PurchaseItemInput {
  skuId: string
  quantity: number
}

export function createCheckoutQuote(addressId: string, items: PurchaseItemInput[]): Promise<CheckoutQuote> {
  return request<CheckoutQuote>({
    url: '/api/v1/checkout/quotes',
    method: 'POST',
    data: { addressId, items }
  })
}

export function createOrder(quoteId: string, idempotencyKey?: string): Promise<OrderView> {
  return request<OrderView>({
    url: '/api/v1/orders',
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey || createIdempotencyKey('ord') },
    data: { quoteId }
  })
}

export function listOrders(params?: { status?: string; cursor?: string; size?: number }): Promise<OrderPage> {
  return request<OrderPage>({
    url: '/api/v1/orders',
    method: 'GET',
    params: {
      status: params?.status,
      cursor: params?.cursor,
      size: params?.size ?? 20
    }
  })
}

export function getOrderDetail(orderNo: string): Promise<OrderView> {
  return request<OrderView>({
    url: `/api/v1/orders/${encodeURIComponent(orderNo)}`,
    method: 'GET'
  })
}

export function cancelOrder(orderNo: string, reason?: string, idempotencyKey?: string): Promise<OrderCancellation> {
  return request<OrderCancellation>({
    url: `/api/v1/orders/${encodeURIComponent(orderNo)}/cancellations`,
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey || createIdempotencyKey('cnl') },
    data: reason ? { reason } : {}
  })
}

export function confirmOrderReceipt(orderNo: string): Promise<OrderReceipt> {
  return request<OrderReceipt>({
    url: `/api/v1/orders/${encodeURIComponent(orderNo)}/receipt`,
    method: 'POST'
  })
}
