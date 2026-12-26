// When an animal was seen: a day, a period of whole months, such as summer 2026, or seasons of any year.
import type { Season } from './api'
import { addDays, addMonths, fullDay, monthOf, monthTitle, today } from './dates'

/** The first and the last day, or seasons of any year; neither when it isn't known. */
export interface Period { seen_from: string | null; seen_to: string | null; seasons: Season[] }

/** How the form asks about it. It offers no periods, but keeps one saved before, or through the API. */
export interface When {
  kind: 'day' | 'seasons' | 'unknown' | 'kept'
  day: string
  seasons: Season[]
  kept: Period | null
}

/** The first month of each season, three months long. */
export const SEASONS: { id: Season; name: string; first: number }[] = [
  { id: 'spring', name: 'wiosna', first: 3 }, { id: 'summer', name: 'lato', first: 6 },
  { id: 'autumn', name: 'jesień', first: 9 }, { id: 'winter', name: 'zima', first: 12 },
]

const month = (year: number, n: number) => `${year}-${String(n).padStart(2, '0')}`
const endOf = (m: string) => addDays(`${addMonths(m, 1)}-01`, -1)

export function periodOf({ kind, day, seasons, kept }: When): Period {
  if (kind === 'kept' && kept) return kept
  return { seen_from: kind === 'day' ? day : null, seen_to: kind === 'day' ? day : null, seasons: kind === 'seasons' ? seasons : [] }
}

export function whenOf({ seen_from, seen_to, seasons }: Period, now = today()): When {
  const kept = seen_from !== seen_to ? { seen_from, seen_to, seasons } : null
  return { kind: kept ? 'kept' : seasons.length > 0 ? 'seasons' : seen_from ? 'day' : 'unknown', day: seen_to ?? now, seasons, kept }
}

/** Adds or removes a season; `all` is the whole year. In the order of the year. */
export function toggleSeason(chosen: Season[], season: Season | 'all'): Season[] {
  if (season === 'all') return chosen.length === SEASONS.length ? [] : SEASONS.map((s) => s.id)
  return SEASONS.map((s) => s.id).filter((id) => (id === season) !== chosen.includes(id))
}

/** E.g. "5 września 2026", "lato 2026", "kwiecień–maj 2026" or, in any year, "wiosna, lato". */
export function periodName({ seen_from: from, seen_to: to, seasons }: Period): string {
  if (seasons.length === SEASONS.length) return 'cały rok'
  if (seasons.length > 0) return SEASONS.filter((s) => seasons.includes(s.id)).map((s) => s.name).join(', ')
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
