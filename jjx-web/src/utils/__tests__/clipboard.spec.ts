import { afterEach, describe, expect, it, vi } from 'vitest'
import { copyText } from '../clipboard'

const original = Object.getOwnPropertyDescriptor(document, 'execCommand')
afterEach(() => {
  vi.unstubAllGlobals()
  if (original) Object.defineProperty(document, 'execCommand', original)
  else Reflect.deleteProperty(document, 'execCommand')
  document.body.innerHTML = ''
})
describe('内网HTTP复制文本', () => {
  it('优先使用Clipboard API', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    expect(await copyText('#292C2F')).toBe(true)
    expect(writeText).toHaveBeenCalledWith('#292C2F')
  })
  it.each([false, true])(
    'Clipboard API缺失或拒绝=%s时退回页面复制并清理节点、恢复焦点',
    async (reject) => {
      vi.stubGlobal(
        'navigator',
        reject ? { clipboard: { writeText: vi.fn().mockRejectedValue(new Error('denied')) } } : {}
      )
      const field = document.createElement('input')
      document.body.appendChild(field)
      field.focus()
      const command = vi.fn(() => {
        expect(document.querySelector('textarea')?.value).toBe('PANTONE 186 C')
        return true
      })
      Object.defineProperty(document, 'execCommand', { configurable: true, value: command })
      expect(await copyText('PANTONE 186 C')).toBe(true)
      expect(command).toHaveBeenCalledWith('copy')
      expect(document.querySelector('textarea')).toBeNull()
      expect(document.activeElement).toBe(field)
    }
  )
  it('浏览器同时禁止两种复制时返回失败且不残留节点', async () => {
    vi.stubGlobal('navigator', {})
    Object.defineProperty(document, 'execCommand', {
      configurable: true,
      value: () => {
        throw new Error('blocked')
      },
    })
    expect(await copyText('text')).toBe(false)
    expect(document.querySelector('textarea')).toBeNull()
  })
})
