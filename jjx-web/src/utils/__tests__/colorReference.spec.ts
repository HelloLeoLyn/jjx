import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import sources from '@/data/color-reference/sources.json'
import {
  loadColorReferences,
  searchColorReferences,
  inferColorReferenceBook,
  colorReferenceRgb,
} from '../colorReference'

describe('三套参考色卡查询', () => {
  it('固定数据的数量、唯一编号、色值和来源许可完整，加载结果复用', async () => {
    const rows = await loadColorReferences()
    expect(await loadColorReferences()).toBe(rows)
    expect(rows).toHaveLength(2897)
    for (const source of sources.libraries) {
      const entries = rows.filter((row) => row.book === source.id)
      expect(entries).toHaveLength(source.count)
      expect(new Set(entries.map((row) => row.code)).size).toBe(source.count)
      expect(entries.every((row) => /^#[0-9A-F]{6}$/.test(row.hex))).toBe(true)
      expect(source.commit).toMatch(/^[a-f0-9]{40}$/)
      expect(source.url).toContain(source.commit)
      expect(
        readFileSync(resolve('src/data/color-reference', source.licenseFile), 'utf8')
      ).toContain('Permission is hereby granted')
    }
  })
  it.each(['RAL 9011', 'ral9011', 'ral-9011', ' 9011 '])(
    '色号%s查到同一 RAL 色样，RGB从HEX推导',
    async (keyword) => {
      const rows = searchColorReferences(await loadColorReferences(), keyword)
      expect(rows).toHaveLength(1)
      expect(rows[0]).toMatchObject({ code: 'RAL 9011', hex: '#292C2F', name: 'Graphite black' })
      expect(colorReferenceRgb(rows[0].hex)).toBe('41, 44, 47')
    }
  )
  it('裸186列出独立C/U候选，不混入1865等近似编号', async () => {
    const rows = searchColorReferences(await loadColorReferences(), '186')
    expect(rows.map((row) => row.code)).toEqual(['PANTONE 186 C', 'PANTONE 186 U'])
    expect(rows[0].hex).not.toBe(rows[1].hex)
  })
  it.each(['186 C', '186-c', 'PANTONE 186C', 'pms 186 c'])('色号%s归一为C版', async (keyword) => {
    const rows = searchColorReferences(await loadColorReferences(), keyword)
    expect(rows.map((row) => row.code)).toEqual(['PANTONE 186 C'])
    expect(inferColorReferenceBook(keyword)).toBe('pantone-c')
  })
  it('完整U版和手选色卡限制匹配范围，支持RAL名称搜索', async () => {
    const rows = await loadColorReferences()
    expect(searchColorReferences(rows, '186U').map((row) => row.code)).toEqual(['PANTONE 186 U'])
    expect(searchColorReferences(rows, '186', 'pantone-u').map((row) => row.code)).toEqual([
      'PANTONE 186 U',
    ])
    expect(searchColorReferences(rows, 'graphite black').map((row) => row.code)).toEqual([
      'RAL 9011',
    ])
    expect(searchColorReferences(rows, '', 'ral-classic')).toHaveLength(215)
  })
  it('未知色号不生成颜色、非法HEX不计算RGB', async () => {
    expect(searchColorReferences(await loadColorReferences(), 'NOT-RECORDED-98765')).toEqual([])
    expect(colorReferenceRgb('9011')).toBe('')
    expect(colorReferenceRgb('#ABC')).toBe('')
  })
})
