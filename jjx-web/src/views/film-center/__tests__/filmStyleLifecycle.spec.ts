import { beforeEach, describe, expect, it } from 'vitest'
import { activateDemoStyle, disableDemoStyle, resetFilmDemoData, voidDemoStyle } from '../mock'

beforeEach(resetFilmDemoData)

/**
 * 色版行状态机（dev-20261208-122）。
 * 130 把产品菲林台账切到真实数据后，页面级 mock 操作入口随之下线；
 * 状态机的纯规则仍由本用例覆盖，页面接真实生命周期接口后补页级用例。
 */
describe('色版行状态与生命周期（dev-20261208-122）', () => {
  it('作废是终态：空原因拒绝、不可重复作废、不可再停用', () => {
    expect(() => voidDemoStyle('ST-2612-0003', '')).toThrow('请填写作废原因')
    voidDemoStyle('ST-2612-0003', '该色不再使用')
    expect(() => voidDemoStyle('ST-2612-0003', '再次作废')).toThrow('不可重复作废')
    expect(() => disableDemoStyle('ST-2612-0003', '停用')).toThrow('已作废')
    expect(() => activateDemoStyle('ST-2612-0003')).toThrow('已作废')
  })
})
