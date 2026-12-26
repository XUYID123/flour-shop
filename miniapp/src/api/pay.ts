import { request } from '@/utils/request'
import { createIdempotencyKey } from '@/utils/trace'
import type { PaymentSession } from '@/types/domain'

export type PaymentProvider = 'MOCK' | 'WECHAT_JSAPI' | 'CORPORATE_TRANSFER' | 'MONTHLY_CREDIT'

export function createPaymentSession(
  orderNo: string,
  provider: PaymentProvider,
  idempotencyKey?: string
): Promise<PaymentSession> {
  return request<PaymentSession>({
    url: '/api/v1/payment-sessions',
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey || createIdempotencyKey('pay') },
    data: { orderNo, provider }
  })
}

export function getPaymentSession(paymentNo: string): Promise<PaymentSession> {
  return request<PaymentSession>({
    url: `/api/v1/payment-sessions/${encodeURIComponent(paymentNo)}`,
    method: 'GET'
  })
}
