import { request } from '@/utils/request'
import { createIdempotencyKey } from '@/utils/trace'
import type { CartAdjustment, CartItem } from '@/types/domain'

export function listCartItems(): Promise<CartItem[]> {
  return request<CartItem[]>({
    url: '/api/v1/cart/items',
    method: 'GET'
  })
}

export function putCartQuantity(skuId: string, quantity: number, key?: string): Promise<CartItem> {
  return request<CartItem>({
    url: `/api/v1/cart/items/${encodeURIComponent(skuId)}`,
    method: 'PUT',
    headers: { 'Idempotency-Key': key || createIdempotencyKey('cart') },
    data: { quantity }
  })
}

export function adjustCartQuantity(skuId: string, delta: number, requestId?: string): Promise<CartAdjustment> {
  return request<CartAdjustment>({
    url: `/api/v1/cart/items/${encodeURIComponent(skuId)}/adjustments`,
    method: 'POST',
    data: {
      delta,
      requestId: requestId || createIdempotencyKey('cadj')
    }
  })
}

export function removeCartItem(skuId: string, key?: string): Promise<void> {
  return request<void>({
    url: `/api/v1/cart/items/${encodeURIComponent(skuId)}`,
    method: 'DELETE',
    headers: { 'Idempotency-Key': key || createIdempotencyKey('cdel') }
  })
}
