import { expect, test } from 'vitest'
import type { Bed, Crop, Garden } from './api'
import { plantsWithoutCrop, repeated, seasonsOf, stateOf } from './crops'
import { rectBetween } from './plan'

const crop = (id: string, species_id: string, year: number, more: Partial<Crop> = {}): Crop =>
  ({ id, bed_id: 'b', species_id, year, stage: 'main', grown_from: null, grown_to: null, notes: null, task_ids: [], event_ids: [], ...more })
const bed: Bed = {
  id: 'b', area_id: 'a', name: 'Skrzynia', place: { x: 1, y: 1, width: 1.2, height: 0.8 },
  crops: [crop('1', 'tomato', 2026), crop('2', 'tomato', 2025), crop('3', 'pea', 2025), crop('4', 'tomato', 2022)],
}

test('the same species in the years of rest is pointed out', () => {
  expect(repeated(bed, { species_id: 'tomato', year: 2027 }, 3)).toEqual([2026, 2025])
  expect(repeated(bed, { id: '1', species_id: 'tomato', year: 2026 }, 3)).toEqual([2025])
  expect(repeated(bed, { species_id: 'pea', year: 2025 }, 3)).toEqual([])
  expect([1, 5, 0].map((rest) => repeated(bed, { species_id: 'tomato', year: 2027 }, rest))).toEqual([[2026], [2026, 2025, 2022], []])
})

test('seasons and state of a crop', () => {
  expect([seasonsOf(crop('', '', 2026, { grown_from: '2026-03-10', grown_to: '2026-07-01' })), seasonsOf(crop('', '', 2026, { grown_from: '2026-12-01' })), seasonsOf(crop('', '', 2026))])
    .toEqual(['wiosna–lato', 'zima', null])
  const state = (year: number, from: string | null, to: string | null) => stateOf({ year, grown_from: from, grown_to: to }, '2026-06-01')
  expect([state(2027, null, null), state(2026, '2026-07-01', null), state(2026, null, null), state(2026, '2026-03-01', '2026-05-01'), state(2025, '2025-05-01', null)])
    .toEqual(['planned', 'planned', 'growing', null, null])
})

test('plants standing in a bed can be added to its history', () => {
  const plant = (id: string, species_id: string, x: number, planted_on: string | null) => ({ id, area_id: 'a', species_id, x, y: 1.5, spread: 0.5, planted_on, notes: null, archived_at: null })
  const garden = { plants: [plant('p', 'basil', 1.5, '2026-05-10'), plant('q', 'basil', 2, '2026-05-10'), plant('r', 'basil', 3, '2026-05-10'), plant('s', 'tomato', 1.2, '2026-05-01')], archived_plants: [] } as unknown as Garden
  expect(plantsWithoutCrop(garden, bed)).toEqual([{ species_id: 'basil', count: 2, grown_from: '2026-05-10', grown_to: null }])
})

test('beds are drawn by quarters of a metre within the area', () => {
  const area = { width: 5, height: 5 }
  expect(rectBetween({ x: 2.1, y: 3 }, { x: 0.9, y: 9 }, area)).toEqual({ x: 1, y: 3, width: 1, height: 2 })
  expect(rectBetween({ x: 2, y: 2 }, { x: 2.05, y: 2.1 }, area)).toBeNull()
})
