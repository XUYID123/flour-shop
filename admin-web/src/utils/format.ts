/**
 * 金额（分 ↔ 元）整数换算工具，避免浮点精度误差。
 */
export function formatFen(fen: number | null | undefined): string {
  if (fen === null || fen === undefined) {
    return '-'
  }
  const safe = Math.round(fen)
  const neg = safe < 0 ? '-' : ''
  const abs = Math.abs(safe)
  return `${neg}¥${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`
}

export function fenToYuanInput(fen: number | null | undefined): string {
  if (fen === null || fen === undefined) {
    return ''
  }
  return (Math.round(fen) / 100).toFixed(2)
}

export function yuanToFen(yuanText: string | number | null | undefined): number | null {
  if (yuanText === null || yuanText === undefined) {
    return null
  }
  const trimmed = String(yuanText).trim()
  if (!trimmed) {
    return null
  }
  const match = trimmed.match(/^([0-9]+)(?:\.([0-9]{1,2}))?$/)
  if (!match) {
    return null
  }
  const whole = Number(match[1])
  const cents = Number((match[2] || '').padEnd(2, '0'))
  return whole * 100 + cents
}

export function formatWeight(gram: number | null | undefined): string {
  if (gram === null || gram === undefined) {
    return '-'
  }
  if (gram >= 1000) {
    const kg = gram / 1000
    return Number.isInteger(kg) ? `${kg} kg` : `${kg.toFixed(2).replace(/0+$/, '').replace(/\.$/, '')} kg`
  }
  return `${gram} g`
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '-'
  }
  return value.replace('T', ' ').slice(0, 19)
}

export function formatOrderStatus(status: string): string {
  const map: Record<string, string> = {
    PREPARING: '锁库中',
    UNPAID: '待付款',
    AWAITING_OFFLINE_CONFIRM: '待确认收款',
    CLOSING: '关单中',
    PAID: '已付款待发货',
    SHIPPED: '已发货',
    COMPLETED: '已完成',
    CLOSED: '已关闭',
    FAILED: '失败'
  }
  return map[status] || status
}

export function formatTier(tier: string): string {
  const map: Record<string, string> = {
    RETAIL: '散客 (RETAIL)',
    VIP: '老客户 (VIP)',
    WHOLESALE: '二批商 (WHOLESALE)'
  }
  return map[tier] || tier
}

export function formatGluten(type: string): string {
  const map: Record<string, string> = {
    HIGH: '高筋粉',
    MEDIUM: '中筋粉',
    LOW: '低筋粉'
  }
  return map[type] || type
}

export function createIdempotencyKey(prefix = 'adm'): string {
  const ts = Date.now().toString(36)
  const arr = new Uint8Array(8)
  crypto.getRandomValues(arr)
  const hex = Array.from(arr, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${prefix}-${ts}-${hex}`
}

export function createTraceId(): string {
  const arr = new Uint8Array(8)
  crypto.getRandomValues(arr)
  return Array.from(arr, (b) => b.toString(16).padStart(2, '0')).join('')
}
