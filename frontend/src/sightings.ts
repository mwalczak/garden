// When an animal was seen: a day, or a period of whole months, such as a season.
import { addDays, addMonths, fullDay, monthOf, monthTitle, today } from './dates'

/** The first and the last day; both null when it isn't known. */
export interface Period { seen_from: string | null; seen_to: string | null }

/** How the form asks about it. Months are 1 to 12; a last month before the first one is in the next year. */
export interface When { kind: 'day' | 'period' | 'unknown'; day: string; first: number; last: number; year: number }

/** The first month of each season, three months long. */
export const SEASONS: { name: string; first: number }[] = [
  { name: 'wiosna', first: 3 }, { name: 'lato', first: 6 }, { name: 'jesień', first: 9 }, { name: 'zima', first: 12 },
]
export const lastOf = (first: number) => (first + 1) % 12 + 1

const month = (year: number, n: number) => `${year}-${String(n).padStart(2, '0')}`
const endOf = (m: string) => addDays(`${addMonths(m, 1)}-01`, -1)
export const monthName = (n: number) => monthTitle(month(2026, n)).split(' ')[0]!

export function periodOf(when: When): Period {
  if (when.kind === 'unknown') return { seen_from: null, seen_to: null }
  if (when.kind === 'day') return { seen_from: when.day, seen_to: when.day }
  return {
    seen_from: `${month(when.year, when.first)}-01`,
    seen_to: endOf(month(when.last < when.first ? when.year + 1 : when.year, when.last)),
  }
}

export function whenOf({ seen_from, seen_to }: Period, now = today()): When {
  const [from, to] = [seen_from ?? now, seen_to ?? now]
  const number = (day: string) => Number(day.slice(5, 7))
  return {
    kind: !seen_from ? 'unknown' : from === to ? 'day' : 'period',
    day: to, first: number(from), last: number(to), year: Number(from.slice(0, 4)),
  }
}

/** E.g. "5 września 2026", "lato 2026" or "kwiecień–maj 2026". */
export function periodName({ seen_from: from, seen_to: to }: Period): string {
  if (!from || !to) return 'nie wiadomo kiedy'
  if (from === to) return fullDay(from)
  const [first, last] = [monthOf(from), monthOf(to)]
  if (!from.endsWith('-01') || to !== endOf(last)) return `${fullDay(from)} – ${fullDay(to)}`
  if (first === last) return monthTitle(first)
  const [fromYear, toYear] = [first.slice(0, 4), last.slice(0, 4)]
  const season = SEASONS.find((s) => first === month(Number(fromYear), s.first) && last === addMonths(first, 2))
  if (season) return `${season.name} ${fromYear === toYear ? fromYear : `${fromYear}/${toYear}`}`
  if (fromYear !== toYear) return `${monthTitle(first)} – ${monthTitle(last)}`
  if (first.endsWith('-01') && last.endsWith('-12')) return `rok ${fromYear}`
  return `${monthTitle(first).split(' ')[0]}–${monthTitle(last)}`
}
