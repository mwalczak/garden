import { expect, test } from 'vitest'
import type { Check, Garden, Health, Occurrence, Product } from './api'
import { history, isAvailable, plantName, state, steps, summary } from './health'

const plant = (id: string, species_id: string, area_id: string, x = 1) => ({ id, species_id, area_id, x, y: 2.5, spread: 1, planted_on: null, notes: null, archived_at: null })
const garden: Garden = {
  id: 'g', name: 'Ogród', role: 'owner', location: null, rest_phases: [], moon_advice: { quarters: [], rest_day: '' }, yearly_dates: [], crop_rest_years: 3,
  areas: [{ id: 'front', name: 'Przód', width: 9, height: 9, zones: [] }, { id: 'back', name: 'Tył', width: 9, height: 9, zones: [] }],
  sections: [],
  species: [{ id: 'rose', name: 'Róża', emoji: '🌹', kind: 'flower', notes: null, archived_at: null, section_ids: [], plant_counts: [] }, { id: 'oak', name: 'Dąb', emoji: '🌳', kind: 'tree', notes: null, archived_at: null, section_ids: [], plant_counts: [] }],
  plants: [plant('r1', 'rose', 'front'), plant('r2', 'rose', 'front', 3), plant('r3', 'rose', 'back'), plant('o1', 'oak', 'back')],
  archived_plants: [{ ...plant('r4', 'rose', 'back'), archived_at: '2026-05-05T10:00:00Z' }],
}
const check = (id: string, checked_on: string, result: Check['result'], about: Partial<Check> = {}): Check =>
  ({ id, checked_on, result, occurrence_id: null, species_id: null, plant_id: null, problem_id: null, severity: null, notes: null, ...about })
const occurrence = (id: string, noticed_on: string, more: Partial<Occurrence> = {}): Occurrence => ({
  id, noticed_on, species_id: 'rose', plant_id: 'r1', problem_id: 'aphids', diagnosis: 'confirmed', symptoms: null, severity: null, resolved_on: null, treatments: [], checks: [], ...more,
})
const washed = { id: 't1', occurrence_id: 'b', done_on: '2026-05-12', method: 'Spłukanie', product_id: null, dose: null, notes: null }
const health: Health = {
  products: [], problems: [], forecasts: [], reminders: [], photos: [],
  occurrences: [
    occurrence('a', '2025-05-10'),
    occurrence('b', '2026-05-10', { treatments: [washed, { ...washed, id: 't2', done_on: '2026-05-20', product_id: 'soap' }], checks: [check('c1', '2026-05-15', 'improved')] }),
    occurrence('c', '2026-06-10', { plant_id: 'r2', problem_id: null, diagnosis: 'undetermined' }),
  ],
  preventive_checks: [check('p', '2026-04-26', 'no_symptoms', { plant_id: 'r1', problem_id: 'aphids', species_id: 'rose' })],
}

test('plants of one species are told apart only when needed', () => {
  expect(plantName(garden, 'o1')).toBe('🌳 Dąb')
  expect(plantName(garden, 'r3')).toBe('🌹 Róża, Tył')
  expect(plantName(garden, 'r2')).toBe('🌹 Róża, Przód (3 m od lewej, 2,5 m od góry)')
  expect(plantName(garden, 'r4')).toBe('🌹 Róża, w archiwum')
  expect(plantName(garden, null, 'rose')).toBe('🌹 Róża, już nie na planie')
})

test('history by plant, problem, product and season', () => {
  const ids = (filter: Parameters<typeof history>[1]) => history(health, filter).map((r) => r.occurrence?.id ?? r.check?.id)
  expect(ids({})).toEqual(['c', 'b', 'p', 'a'])
  expect(ids({ plant: 'r1', year: '2026' })).toEqual(['b', 'p'])
  expect(ids({ problem: 'aphids' })).toEqual(['b', 'p', 'a'])
  expect(ids({ product: 'soap' })).toEqual(['b'])
})

test('an occurrence tells what was done and how it goes', () => {
  const [a, b] = health.occurrences
  expect([summary(a!), summary(b!)]).toEqual(['bez zabiegów', '2 zabiegi, poprawa'])
  expect(steps(b!).map((s) => s.date)).toEqual(['2026-05-12', '2026-05-15', '2026-05-20'])
})

test('an old occurrence nobody closed is not still going on', () => {
  expect(health.occurrences.map((o) => state(o, '2026-06-30'))).toEqual([null, 'open', 'open'])
  expect(state(occurrence('d', '2026-06-01', { resolved_on: '2026-06-10' }), '2026-06-30')).toBe('resolved')
})

test('expired and used up products are not available', () => {
  const product = (more: Partial<Product>): Product =>
    ({ id: 'x', name: 'x', active_substance: null, purpose: null, amount: null, unit: null, expires_on: null, used_up_on: null, notes: null, ...more })
  const available = [{}, { expires_on: '2026-05-01' }, { expires_on: '2026-04-30' }, { used_up_on: '2026-01-01' }].map((p) => isAvailable(product(p), '2026-05-01'))
  expect(available).toEqual([true, true, false, false])
})
