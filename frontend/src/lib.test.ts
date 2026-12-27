import { expect, test } from 'vitest'
import { addDays, addMonths, monthGrid, relativeDay, yearBefore, yearlyOn } from './dates'
import { plantCount } from './labels'
import { cellsBy, paintCells, rectangle, snap, strips } from './plan'
import { MAIN_PHASES, moonTimes, skyOf, sunTimes } from './sky'
import almanac from './sky.test.json'

test('month grid has whole weeks from Monday', () => {
  const may = monthGrid('2026-05')
  expect([may[0], may.at(-1), may.length]).toEqual(['2026-04-27', '2026-05-31', 35])
  expect(monthGrid('2027-02')).toHaveLength(28)
})

test('dates cross months, years and daylight saving changes', () => {
  expect(addDays('2026-03-28', 2)).toBe('2026-03-30')
  expect(addDays('2026-01-01', -1)).toBe('2025-12-31')
  expect(addMonths('2026-12', 1)).toBe('2027-01')
  expect(['2027-01-01', '2028-02-29'].map(yearBefore)).toEqual(['2026-01-01', '2027-02-28'])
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

test('cells painted over go back to what was on each', () => {
  const zones = paintCells(rectangle({ row: 0, col: 0 }, { row: 0, col: 1 }).map((c) => ({ ...c, zone: 'grass' as const })), [{ row: 0, col: 1 }], 'water')
  const painted = rectangle({ row: 0, col: 0 }, { row: 1, col: 1 })
  const before = cellsBy(painted, (c) => zones.find((z) => z.row === c.row && z.col === c.col)?.zone ?? null)
  const back = [...before].reduce((all, [zone, cells]) => paintCells(all, cells, zone), paintCells(zones, painted, 'water'))
  expect(back.sort((a, b) => a.col - b.col)).toEqual(zones)
})

/** Minutes between two clock times; `null` only matches `null`. */
const apart = (a: string | null, b: string | null) => {
  if (a === null || b === null) return a === b ? 0 : Infinity
  const minutes = (time: string) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3))
  return Math.abs(minutes(a) - minutes(b))
}

/** As the API gives it: the quarters from the new moon on. */
const moon_advice = { quarters: [0, 1, 2, 3].map((n) => ({ icon: '', name: `${n}`, period: `Kiedy ${n}.`, advice: `Co ${n}.` })), rest_day: 'Odpoczynek' }

test.each(almanac)('the sky of $day in $location.place', ({ day, location, sun, moon, phase }) => {
  const [sunNow, moonNow, sky] = [sunTimes(day, location), moonTimes(day, location), skyOf(day, { location, rest_phases: [], moon_advice })]
  expect(apart(sunNow.rise, sun.rise), 'sunrise').toBeLessThan(3)
  expect(apart(sunNow.set, sun.set), 'sunset').toBeLessThan(3)
  expect(apart(moonNow.rise, moon.rise), 'moonrise').toBeLessThan(3)
  expect(apart(moonNow.set, moon.set), 'moonset').toBeLessThan(3)
  expect(apart(sky.phase.main?.time ?? null, phase?.time ?? null), 'phase').toBeLessThan(3)
  if (phase) expect(sky.phase.name).toBe(MAIN_PHASES.find((p) => p.id === phase.id)!.name)
})

test('quarters last from the day of their phase to the day before the next', () => {
  const warsaw = { place: 'Piaseczno', latitude: 52.08, longitude: 21.02, time_zone: 'Europe/Warsaw' }
  const days = ['2026-12-23', '2026-12-24', '2026-12-29', '2026-12-30', '2027-01-06', '2027-01-07'].map((d) => skyOf(d, { location: warsaw, rest_phases: ['full_moon'], moon_advice }))
  expect(days.map((d) => d.quarter.name)).toEqual(['1', '2', '2', '3', '3', '0'])
  expect(days.map((d) => d.phase.main?.icon)).toEqual([undefined, '🌕', undefined, '🌗', undefined, '🌑'])
  expect(days[0]!.phase.name).toBe('Przybywający garbaty')
  // A rest day gives no advice on sowing.
  expect(days.map((d) => d.rest)).toEqual([false, true, false, false, false, false])
  expect(days.slice(1, 3).map((d) => d.quarter.about)).toEqual(['Kiedy 2.', 'Kiedy 2. Co 2.'])
})

test('dates of every year', () => {
  const dates = [{ month: 5, day: 12, name: 'Pankracy' }, { month: 2, day: 29, name: 'Rocznica' }, { month: 5, day: 12, name: 'Imieniny' }]
  const names = (day: string) => yearlyOn(dates, day).map((d) => d.name)
  expect(['2026-05-12', '2027-05-12'].map(names)).toEqual([['Pankracy', 'Imieniny'], ['Pankracy', 'Imieniny']])
  expect(['2026-05-11', '2026-06-12', '2026-02-27', '2028-02-28', '2026-03-01'].flatMap(names)).toEqual([])
  expect(['2026-02-28', '2028-02-29'].map(names)).toEqual([['Rocznica'], ['Rocznica']])
})
