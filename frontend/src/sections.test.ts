import { expect, test } from 'vitest'
import type { Garden, Section } from './api'
import { markCount } from './labels'
import { cellsOn, firstCell, knownPlants, markCells, outline, pieces, sectionAt, sectionName, sectionsOf, suggestedSection, withoutPlant } from './sections'

const cell = (row: number, col: number) => ({ row, col })
const section = (id: string, number: number, cells: [number, number][]): Section => ({ id, number, name: null, places: [{ area_id: 'front', cells: cells.map(([r, c]) => cell(r, c)) }] })
const sections = [section('a', 1, [[0, 0], [0, 1], [1, 1]]), section('b', 2, [[3, 3]])]

test('a point is in the section of its square metre', () => {
  const at = (x: number, y: number, area = 'front') => sectionAt(sections, area, { x, y })?.id
  expect([at(0.5, 0.5), at(1.9, 1.9), at(0.5, 1.5), at(3, 3), at(0.5, 0.5, 'back')]).toEqual(['a', 'a', undefined, 'b', undefined])
  expect([sectionName({ number: 1, name: 'Warzywnik' }), sectionName({ number: 2, name: null })]).toEqual(['1. Warzywnik', 'Strefa 2'])
})

test('a square metre moves from one section to another, or out of any', () => {
  const moved = markCells(sections, 'front', [cell(0, 1), cell(3, 4)], 'b')
  expect(moved.map((s) => cellsOn(s, 'front').length)).toEqual([2, 3])
  const cleared = markCells(moved, 'front', [cell(3, 3), cell(3, 4), cell(0, 1)], null)
  expect(cleared.map((s) => s.places.length)).toEqual([1, 0])
  expect(markCells(sections, 'back', [cell(0, 0)], 'a')[0]!.places.map((p) => p.area_id)).toEqual(['front', 'back'])
})

test('the border goes only around', () => {
  expect(outline([cell(0, 0), cell(0, 1)], 10).split('M').length - 1).toBe(6)
  expect(firstCell([cell(2, 0), cell(1, 5), cell(1, 3)])).toEqual(cell(1, 3))
})

test('each separate part is numbered', () => {
  expect(pieces([cell(0, 0), cell(3, 3), cell(1, 1), cell(0, 1), cell(4, 4)]).map((p) => p.length)).toEqual([3, 1, 1])
})

test('a chosen plant suggests its section, and never undoes what the user picked', () => {
  const plant = (id: string, x: number, y: number) => ({ id, species_id: 'rose', area_id: 'front', x, y, spread: 1, planted_on: null, notes: null, archived_at: null })
  const garden = { sections, plants: [plant('in-a', 0.5, 0.5), plant('in-b', 3.5, 3.5), plant('out', 8, 8)], archived_plants: [] } as unknown as Garden
  expect(suggestedSection(garden, null, null, 'in-a')).toBe('a')
  expect(suggestedSection(garden, 'a', 'in-a', 'in-b')).toBe('b')
  // Off the plant that suggested it, or onto one that stands in none.
  expect(suggestedSection(garden, 'a', 'in-a', null)).toBe(null)
  expect(suggestedSection(garden, 'a', 'in-a', 'out')).toBe(null)
  expect(suggestedSection(garden, 'b', 'in-a', null)).toBe('b')
})

test('the number of plants in a section is not that of the marks', () => {
  const rose = { plant_counts: [{ section_id: 'a', count: 50 }] }
  expect([knownPlants(rose, 'a'), knownPlants(rose, 'b'), knownPlants(undefined, 'a')]).toEqual([50, null, null])
  expect([1, 3, 11].map(markCount)).toEqual(['1 znacznik', '3 znaczniki', '11 znaczników'])
})

test('a species grows where its plants stand and where it was put, and stays there without a plant', () => {
  const plant = { id: 'p', species_id: 'rose', area_id: 'front', x: 3.5, y: 3.5, archived_at: null }
  const rose = { id: 'rose', section_ids: ['b', 'a'] }
  const garden = { sections, plants: [plant], archived_plants: [], species: [{ id: 'rose', section_ids: [] as string[] }] } as unknown as Garden
  const grows = (g: Garden, species: { id: string; section_ids: string[] }) => sectionsOf(g, species).map((s) => s.id)
  expect([grows(garden, rose), grows(garden, garden.species[0]!)]).toEqual([['a', 'b'], ['b']])
  const after = withoutPlant(garden, 'p')
  expect([after.plants.length, after.species[0]!.section_ids]).toEqual([0, ['b']])
})
