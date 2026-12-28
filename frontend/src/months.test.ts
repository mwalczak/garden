import { expect, test } from 'vitest'
import { worksOf } from './months'

test('works of a month are only in their years', () => {
  const work = { id: 'a', work: 'Oprysk', from_year: 2026, until_year: null, skipped: [2028], done: [] }
  const months = [{ month: 5, entries: [work, { ...work, id: 'b', from_year: 2027, until_year: 2027, skipped: [] }] }]
  const ids = (year: number, month = 5) => worksOf(months, year, month).map((w) => w.id)
  expect([ids(2025), ids(2026), ids(2027), ids(2028), ids(2029)]).toEqual([[], ['a'], ['a', 'b'], [], ['a']])
  expect(ids(2027, 6)).toEqual([])
})
