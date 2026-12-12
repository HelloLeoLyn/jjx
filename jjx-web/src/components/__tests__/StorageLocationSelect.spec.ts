import { describe, expect, it } from 'vitest'
import { defineComponent } from 'vue'
import { mount } from '@vue/test-utils'
import StorageLocationSelect from '../StorageLocationSelect.vue'
import { filterLocations, normalizeLocation, recentLocationOptions } from '../storageLocation'

const ElAutocompleteStub = defineComponent({
  name: 'ElAutocomplete',
  props: ['modelValue', 'placeholder', 'maxlength', 'disabled', 'clearable', 'fetchSuggestions'],
  emits: ['update:modelValue'],
  template: '<input class="autocomplete-stub" :value="modelValue" />',
})

const suggestionsOf = (wrapper: ReturnType<typeof mountSelect>, query: string) => {
  const fetch = wrapper.findComponent(ElAutocompleteStub).props('fetchSuggestions') as (
    query: string,
    done: (items: { value: string }[]) => void,
  ) => void
  let items: { value: string }[] = []
  fetch(query, (next) => {
    items = next
  })
  return items.map((item) => item.value)
}

const mountSelect = (props: Record<string, unknown> = {}) =>
  mount(StorageLocationSelect, {
    props: { modelValue: '', ...props },
    global: { stubs: { ElAutocomplete: ElAutocompleteStub } },
  })

describe('存放位置候选归一化', () => {
  it('trim、全角转半角、忽略大小写归一化', () => {
    expect(normalizeLocation('  ＩＮＫ－Ａ１／０３  ')).toBe('ink-a1/03')
    expect(normalizeLocation('\u3000FL－B3\u3000')).toBe('fl-b3')
    expect(normalizeLocation(null)).toBe('')
  })

  it('按最近使用顺序去重并截断 10 条', () => {
    const candidates = [
      'INK-A1-03',
      ' ink-a1-03 ',
      'ＩＮＫ－Ａ１－０３',
      '',
      'INK-B2-01',
      ...Array.from({ length: 15 }, (_, index) => `T-${index}`),
    ]
    const options = recentLocationOptions(candidates)
    expect(options).toHaveLength(10)
    expect(options.slice(0, 2)).toEqual(['INK-A1-03', 'INK-B2-01'])
    expect(options.some((value) => value === 'ink-a1-03' || value === 'ＩＮＫ－Ａ１－０３')).toBe(false)
    expect(options[9]).toBe('T-7')
  })

  it('输入按包含匹配过滤，空输入回退全部候选', () => {
    const candidates = ['INK-A1-03', 'INK-B2-01', 'W01-05']
    expect(filterLocations(candidates, 'b2')).toEqual(['INK-B2-01'])
    expect(filterLocations(candidates, 'Ｗ０１')).toEqual(['W01-05'])
    expect(filterLocations(candidates, '')).toHaveLength(3)
  })
})

describe('StorageLocationSelect 组件', () => {
  it('把去重后的候选交给 el-autocomplete，并可继续输入新值', async () => {
    const wrapper = mountSelect({ candidates: ['W01-05', ' w01-05 ', 'W02-01'], placeholder: '如 W01-05（排-槽）' })
    expect(suggestionsOf(wrapper, '')).toEqual(['W01-05', 'W02-01'])
    expect(suggestionsOf(wrapper, '0 2')).toEqual([])
    expect(suggestionsOf(wrapper, '02')).toEqual(['W02-01'])
    const autocomplete = wrapper.findComponent(ElAutocompleteStub)
    expect(autocomplete.props('placeholder')).toBe('如 W01-05（排-槽）')
    await autocomplete.vm.$emit('update:modelValue', 'W09-09')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['W09-09'])
  })

  it('maxlength 透传，默认 200', () => {
    expect(mountSelect().findComponent(ElAutocompleteStub).props('maxlength')).toBe(200)
    expect(mountSelect({ maxlength: 64 }).findComponent(ElAutocompleteStub).props('maxlength')).toBe(64)
  })
})
