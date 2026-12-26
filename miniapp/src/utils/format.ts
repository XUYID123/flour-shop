/**
 * 金额（分 → 元）与重量（克 → kg）格式化工具，避免浮点精度误差。
 */
export function formatFen(fen: number | null | undefined, hidden = false): string {
  if (hidden || fen === null || fen === undefined) {
    return '登录后看批发价'
  }
  const safe = Math.round(fen)
  const negative = safe < 0 ? '-' : ''
  const abs = Math.abs(safe)
  const yuan = Math.floor(abs / 100)
  const cents = String(abs % 100).padStart(2, '0')
  return `${negative}¥${yuan}.${cents}`
}

export function formatWeight(gram: number | null | undefined): string {
  if (gram === null || gram === undefined) {
    return '-'
  }
  if (gram >= 1000) {
    const kg = gram / 1000
    return Number.isInteger(kg) ? `${kg}kg` : `${kg.toFixed(2).replace(/0+$/, '').replace(/\.$/, '')}kg`
  }
  return `${gram}g`
}

export function formatGluten(type: string | undefined): string {
  switch (type) {
    case 'HIGH':
      return '高筋粉'
    case 'MEDIUM':
      return '中筋粉'
    case 'LOW':
      return '低筋粉'
    default:
      return type || '小麦粉'
  }
}

export function formatOrderStatus(status: string): string {
  const map: Record<string, string> = {
    PREPARING: '锁库处理中',
    UNPAID: '待支付',
    AWAITING_OFFLINE_CONFIRM: '待确认对公收款',
    CLOSING: '关单中',
    PAID: '已支付待发货',
    SHIPPED: '已发货',
    COMPLETED: '已完成',
    CLOSED: '已关闭',
    FAILED: '下单失败'
  }
  return map[status] || status
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '-'
  }
  return value.replace('T', ' ').slice(0, 19)
}

export function maskPhone(phone: string | null | undefined): string {
  if (!phone || phone.length < 7) {
    return phone || '-'
  }
  return `${phone.slice(0, 3)}****${phone.slice(-4)}`
}
