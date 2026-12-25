import { expect, test } from 'vitest'
import { addDays, addMonths, monthGrid, relativeDay } from './dates'
import { plantCount } from './labels'
import { paintCells, rectangle, snap, strips } from './plan'

test('month grid has whole weeks from Monday', () => {
  const may = monthGrid('2026-05')
  expect([may[0], may.at(-1), may.length]).toEqual(['2026-04-27', '2026-05-31', 35])
  expect(monthGrid('2027-02')).toHaveLength(28)
})

test('dates cross months, years and daylight saving changes', () => {
  expect(addDays('2026-03-28', 2)).toBe('2026-03-30')
  expect(addDays('2026-01-01', -1)).toBe('2025-12-31')
  expect(addMonths('2026-12', 1)).toBe('2027-01')
  expect(relativeDay('2026-05-02', '2026-05-01')).toBe('jutro')
})

test('Polish plurals', () => {
  expect([1, 3, 5, 12, 22, 149].map(plantCount)).toEqual(
    ['1 roślina', '3 rośliny', '5 roślin', '12 roślin', '22 rośliny', '149 roślin'])
})

test('plants snap to the grid and stay inside', () => {
  const area = { width: 10, height: 5 }
  expect(snap(3.6, 2.4, 1, area)).toEqual({ x: 3.5, y: 2.5 })
  expect(snap(3.3, 2.7, 0.5, area)).toEqual({ x: 3.25, y: 2.75 })
  expect(snap(-4, 9, 1, area)).toEqual({ x: 0.5, y: 4.5 })
  // Wider than the area: in the middle.
  expect(snap(9, 0, 12, area)).toEqual({ x: 5, y: 2.5 })
})

test('painting replaces zones and strips join them', () => {
  const grass = paintCells([], rectangle({ row: 1, col: 3 }, { row: 0, col: 0 }), 'grass')
  expect(grass).toHaveLength(8)
  const zones = paintCells(paintCells(grass, [{ row: 0, col: 1 }], 'water'), [{ row: 1, col: 3 }], null)
  expect(strips(zones)).toEqual([
    { row: 0, col: 0, length: 1, zone: 'grass' },
    { row: 0, col: 1, length: 1, zone: 'water' },
    { row: 0, col: 2, length: 2, zone: 'grass' },
    { row: 1, col: 0, length: 3, zone: 'grass' },
  ])
})
