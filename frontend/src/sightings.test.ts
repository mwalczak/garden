import { expect, test } from 'vitest'
import type { Season } from './api'
import { lastOf, periodName, periodOf, toggleSeason, whenOf } from './sightings'

test.each([
  ['2026-09-05', '2026-09-05', '5 września 2026'],
  ['2026-06-01', '2026-08-31', 'lato 2026'],
  ['2026-12-01', '2027-02-28', 'zima 2026/2027'],
  ['2026-04-01', '2026-05-31', 'kwiecień–maj 2026'],
  ['2026-07-01', '2026-07-31', 'lipiec 2026'],
  ['2026-11-01', '2027-01-31', 'listopad 2026 – styczeń 2027'],
  ['2026-01-01', '2026-12-31', 'rok 2026'],
  ['2026-06-03', '2026-07-10', '3 czerwca 2026 – 10 lipca 2026'],
  [null, null, 'nie wiadomo kiedy'],
])('from %s to %s is "%s"', (seen_from, seen_to, name) => expect(periodName({ seen_from, seen_to, seasons: [] })).toBe(name))

test('the form gives back the period it was opened with', () => {
  for (const [seen_from, seen_to] of [['2026-09-05', '2026-09-05'], ['2026-06-01', '2026-08-31'], ['2027-12-01', '2028-02-29'], [null, null]] as const) {
    expect(periodOf(whenOf({ seen_from, seen_to, seasons: [] }))).toEqual({ seen_from, seen_to, seasons: [] })
  }
  expect([3, 6, 9, 12].map(lastOf)).toEqual([5, 8, 11, 2])
})

test('seasons of any year', () => {
  const name = (seasons: Season[]) => periodName({ seen_from: null, seen_to: null, seasons })
  const year = toggleSeason(['summer'], 'all')
  expect(name(year)).toBe('cały rok')
  // Without one of them it isn't the whole year, and the others stay.
  const rest = toggleSeason(year, 'winter')
  expect(name(rest)).toBe('wiosna, lato, jesień')
  expect(name(toggleSeason(rest, 'winter'))).toBe('cały rok')
  expect(toggleSeason(year, 'all')).toEqual([])
  const period = { seen_from: null, seen_to: null, seasons: rest }
  expect(periodOf(whenOf(period))).toEqual(period)
})
