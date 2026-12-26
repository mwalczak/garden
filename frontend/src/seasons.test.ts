import { expect, test } from 'vitest'
import type { GardenEvent } from './api'
import { shiftBetween, signs } from './seasons'

const event = (name: string, day: string, first_sign = true): GardenEvent => ({ id: `${name} ${day}`, name, day, notes: null, species_id: null, plant_id: null, first_sign })

test('first signs of the same name are compared between years', () => {
  const found = signs([
    event('Pierwszy przymrozek', '2026-10-09'),
    event('Pierwszy krokus', '2024-03-02'),
    event('pierwszy krokus ', '2026-02-24'),
    event('Pierwszy krokus', '2026-03-05'),
    event('Pierwszy krokus', '2025-03-04', false),
  ])
  expect(found.map((s) => [s.name, s.years.map((y) => [y.year, y.event.day, y.shift])])).toEqual([
    ['pierwszy krokus ', [['2026', '2026-02-24', -6], ['2024', '2024-03-02', null]]],
    ['Pierwszy przymrozek', [['2026', '2026-10-09', null]]],
  ])
})

test('days are compared the shorter way round the New Year', () => {
  expect(shiftBetween('2024-12-30', '2026-01-02')).toBe(3)
  expect(shiftBetween('2024-02-29', '2026-03-01')).toBe(0)
})
