import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import Status from '../FilmStyleCopyStatus.vue'
const global = { stubs: { ElButton: { template: '<button><slot/></button>' } } }
const empty = { availableCopyCount: 0, directCopyCount: 0, sharedCopyCount: 0, pendingIssueCount: 0, pendingReceiveCount: 0, availability: 'MISSING' }
it('有本行和共版可用片时展示去重总数、来源分项及两个待办阶段', async () => {
  const w = mount(Status, { props: { summary: { ...empty, availableCopyCount: 3, directCopyCount: 2, sharedCopyCount: 1, pendingIssueCount: 1, pendingReceiveCount: 2, availability: 'DIRECT' } }, global })
  for (const text of ['有可用片 · 3 张','本行 2 · 共版 1','待出片 1 张','待回片 2 张']) expect(w.text()).toContain(text)
  await w.find('button').trigger('click'); expect(w.emitted('view')).toHaveLength(1); w.unmount()
})
it('待出片和待回片不冒充可用片，没有资料时不冒充缺片', async () => {
  const w = mount(Status, { props: { summary: { ...empty, pendingIssueCount: 2, pendingReceiveCount: 1 } }, global })
  expect(w.text()).toContain('无可用底片'); expect(w.text()).toContain('待出片 2 张'); expect(w.text()).toContain('待回片 1 张')
  await w.setProps({ summary: null }); expect(w.text()).toBe('底片情况未加载'); expect(w.find('button').exists()).toBe(false); w.unmount()
})
it('仅通过共版可用时显示共版来源', () => {
  const w = mount(Status, { props: { summary: { ...empty, availableCopyCount: 1, sharedCopyCount: 1, availability: 'SHARED' } }, global })
  expect(w.text()).toContain('共版可用 · 1 张'); expect(w.text()).not.toContain('有可用片'); w.unmount()
})
