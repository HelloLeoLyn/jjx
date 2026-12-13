import { describe, it, expect } from 'vitest'
import { SLOT_MAX, SLOT_MIN, firstSlotConflict, isValidSlotNo, slotLabel } from '../inventorySlot'

/**
 * dev-20261213-017：格内序号 1-99、同格唯一、展示「库位路径-序号」。
 * 与后端 InventorySlotNoServiceTest / InventorySlotNoMysqlTest 同口径。
 */
describe('inventorySlot 格内序号', () => {
  it('展示为 库位路径-序号，未编号只显示库位', () => {
    expect(slotLabel('F区-01架-03层-02格', 3)).toBe('F区-01架-03层-02格-3')
    expect(slotLabel('F区-01架-03层-02格', null)).toBe('F区-01架-03层-02格')
    expect(slotLabel('F区-01架-03层-02格')).toBe('F区-01架-03层-02格')
    expect(slotLabel(null, 3)).toBe('3')
    expect(slotLabel('', null)).toBe('-')
    expect(slotLabel('F区', 0)).toBe('F区')
    expect(slotLabel('F区', 100)).toBe('F区')
  })

  it('只接受 1-99 的整数，空值表示不编号', () => {
    expect(isValidSlotNo(1)).toBe(true)
    expect(isValidSlotNo(SLOT_MAX)).toBe(true)
    expect(isValidSlotNo(0)).toBe(false)
    expect(isValidSlotNo(SLOT_MAX + 1)).toBe(false)
    expect(isValidSlotNo(1.5)).toBe(false)
    expect(isValidSlotNo(null)).toBe(false)
    expect(isValidSlotNo('')).toBe(false)
    expect(SLOT_MIN).toBe(1)
  })

  it('同格重复序号被拒，异格同号允许', () => {
    expect(firstSlotConflict([{ locationId: 1, slotNo: 2 }])).toBeNull()
    expect(
      firstSlotConflict([
        { locationId: 1, slotNo: 2 },
        { locationId: 1, slotNo: 2 },
      ])
    ).toContain('重复')
    expect(
      firstSlotConflict([
        { locationId: 1, slotNo: 2 },
        { locationId: 2, slotNo: 2 },
      ])
    ).toBeNull()
  })

  it('命中目标格已占用序号时提示换号，未填序号的行不校验', () => {
    expect(firstSlotConflict([{ locationId: 9, slotNo: 4 }], { 9: [4] })).toContain('已被该格占用')
    expect(firstSlotConflict([{ locationId: 9, slotNo: 5 }], { 9: [4] })).toBeNull()
    expect(firstSlotConflict([{ locationId: 9, slotNo: null }, { locationId: 9, slotNo: null }])).toBeNull()
  })

  it('越界序号直接给出 1-99 提示', () => {
    expect(firstSlotConflict([{ locationId: 1, slotNo: 100 }])).toContain('1-99')
  })
})
