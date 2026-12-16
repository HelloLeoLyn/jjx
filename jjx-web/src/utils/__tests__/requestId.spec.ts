import { afterEach, describe, expect, it, vi } from 'vitest'
import { newRequestId } from '../requestId'

describe('newRequestId', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('uses crypto.randomUUID when available', () => {
    vi.stubGlobal('crypto', { randomUUID: () => 'uuid-1' })
    expect(newRequestId()).toBe('uuid-1')
  })

  it('falls back without randomUUID (insecure context)', () => {
    vi.stubGlobal('crypto', {})
    expect(newRequestId()).toMatch(/^req-/)
  })

  it('uses getRandomValues when available and formats a uuid', () => {
    vi.stubGlobal('crypto', {
      getRandomValues: (bytes: Uint8Array) => {
        bytes.fill(1)
        return bytes
      },
    })
    expect(newRequestId()).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
    )
  })
})
