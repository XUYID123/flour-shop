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
 * 生成幂等键（满足后端 [A-Za-z0-9._:-]{16,128} 校验规则）。
 */
export function createIdempotencyKey(prefix = 'mp'): string {
  const safePrefix = prefix.replace(/[^A-Za-z0-9._:-]/g, '').slice(0, 12) || 'mp'
  const ts = Date.now().toString(36)
  const rand = createTraceId()
  return `${safePrefix}-${ts}-${rand}`
}
