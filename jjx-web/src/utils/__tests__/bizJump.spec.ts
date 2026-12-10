import { describe, expect, it } from 'vitest'
import { resolveJump } from '../bizJump'

describe('工程管理资源菜单跳转', () => {
  it.each(['film', 'screen', 'die', 'print-resources'])('历史%s通知迁移路径并保留参数和锚点', (page) => {
    expect(resolveJump('legacy', 12, `/engineering/resource/${page}?versionId=12#detail`)).toEqual({
      path: `/engineering/${page}`, query: { versionId: '12' }, hash: '#detail',
    })
  })
  it('旧菲林事件改落工程管理「产品菲林」，不再指旧档案页（dev-20261208-153）', () => {
    expect(resolveJump('product.film.approved', 12)?.path).toBe('/engineering/products')
  })
  it('不改写其他模块地址，仍拒绝外站链接', () => {
    expect(resolveJump('legacy', 12, '/engineering/resource/other')?.path).toBe('/engineering/resource/other')
    expect(resolveJump('legacy', 12, '//example.com/engineering/resource/film')).toBeNull()
  })
})
