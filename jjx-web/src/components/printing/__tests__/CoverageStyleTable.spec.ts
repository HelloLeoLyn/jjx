import { describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import CoverageStyleTable from '../CoverageStyleTable.vue'

const rows = [
  {
    key: '11',
    productLabel: 'YL-001 MEOO',
    styleNo: 'ST-11',
    name: '反印黑色',
    colorNo: '9001',
    versionLabel: 'V6',
  },
]

describe('色版行表格', () => {
  it('五列按固定表头渲染，行内容来自传入数据', async () => {
    const wrapper = mount(CoverageStyleTable, { props: { rows } })
    await flushPromises()

    const text = wrapper.text()
    for (const value of ['产品', '色版号', '名称', '色号', '版本', 'YL-001 MEOO', 'ST-11', '反印黑色', '9001', 'V6']) {
      expect(text).toContain(value)
    }
    wrapper.unmount()
  })

  it('网版详情把版本列写成来源版本，空态用传入文案而不是默认文案', async () => {
    const wrapper = mount(CoverageStyleTable, {
      props: { rows: [], versionLabel: '来源版本', emptyText: '来源快照缺失，无法解析覆盖色版。' },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('来源版本')
    expect(wrapper.text()).toContain('来源快照缺失，无法解析覆盖色版。')
    expect(wrapper.text()).not.toContain('未记录覆盖色版（历史片缺少来源快照）。')
    wrapper.unmount()
  })
})
