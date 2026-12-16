/** 生成请求/幂等标识。非 https 且非 localhost 的非安全上下文没有 crypto.randomUUID，需要兜底。 */
function randomHex(): string {
  return Math.random().toString(16).slice(2, 10).padEnd(8, '0')
}

export function newRequestId(): string {
  const c = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined
  if (c && typeof c.randomUUID === 'function') {
    try {
      return c.randomUUID()
    } catch {
      /* 少数环境 randomUUID 存在但调用抛错，继续走兜底。 */
    }
  }
  if (c && typeof c.getRandomValues === 'function') {
    const bytes = new Uint8Array(16)
    c.getRandomValues(bytes)
    bytes[6] = (bytes[6] & 0x0f) | 0x40
    bytes[8] = (bytes[8] & 0x3f) | 0x80
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
  }
  return `req-${Date.now().toString(16)}-${randomHex()}-${randomHex()}`
}
