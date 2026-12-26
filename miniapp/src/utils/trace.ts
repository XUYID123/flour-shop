const TRACE_CHARS = '0123456789abcdef'

/**
 * 生成 16 位十六进制 X-Trace-Id，与后端 TraceContext 格式一致。
 */
export function createTraceId(): string {
  let out = ''
  for (let i = 0; i < 16; i += 1) {
    out += TRACE_CHARS[Math.floor(Math.random() * 16)]
  }
  return out
}

/**
 * 生成 36 位标准 UUID v7（48 位毫秒时间戳 + version=7 + variant=2，满足后端 CartRequestId 严格校验）。
 */
export function createUuidV7(): string {
  const now = BigInt(Date.now())
  const bytes = new Array<number>(16)
  for (let i = 0; i < 6; i += 1) {
    bytes[i] = Number((now >> BigInt((5 - i) * 8)) & 0xffn)
  }
  for (let i = 6; i < 16; i += 1) {
    bytes[i] = Math.floor(Math.random() * 256)
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x70
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = bytes.map((b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

/**
 * 生成幂等键（满足后端 [A-Za-z0-9._:-]{16,128} 校验规则）。
 */
export function createIdempotencyKey(prefix = 'mp'): string {
  const safePrefix = prefix.replace(/[^A-Za-z0-9._:-]/g, '').slice(0, 12) || 'mp'
  const ts = Date.now().toString(36)
  const rand = createTraceId()
  return `${safePrefix}-${ts}-${rand}`
}
