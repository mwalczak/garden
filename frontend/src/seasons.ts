import type { GardenEvent } from './api'

/** The first sign of one name in each year, latest first. `shift`: days later than in the year below, or earlier when negative. */
export interface Sign { name: string; years: { year: string; event: GardenEvent; shift: number | null }[] }

const sameName = (name: string) => name.trim().toLocaleLowerCase('pl')

/** The day of a year that isn't a leap one, so that dates of different years can be compared. */
const dayOfYear = (day: string) => Date.parse(`2025-${day.slice(5) === '02-29' ? '03-01' : day.slice(5)}`) / 86_400_000

/** How many days later in its year than `before`, the shorter way round the New Year. */
export function shiftBetween(before: string, day: string): number {
  const days = dayOfYear(day) - dayOfYear(before)
  return days > 182 ? days - 365 : days < -182 ? days + 365 : days
}

/** The marked events by name, in the order they come in a year. Of those marked in one year the earliest counts. */
export function signs(events: GardenEvent[]): Sign[] {
  const byName = new Map<string, Map<string, GardenEvent>>()
  for (const event of events.filter((e) => e.first_sign).sort((a, b) => a.day.localeCompare(b.day))) {
    const years = byName.get(sameName(event.name)) ?? new Map<string, GardenEvent>()
    byName.set(sameName(event.name), years)
    if (!years.has(event.day.slice(0, 4))) years.set(event.day.slice(0, 4), event)
  }
  return [...byName.values()]
    .map((years) => {
      const latest = [...years].reverse()
      return {
        name: latest[0]![1].name,
        years: latest.map(([year, event], i) => {
          const before = latest[i + 1]?.[1]
          return { year, event, shift: before ? shiftBetween(before.day, event.day) : null }
        }),
      }
    })
    .sort((a, b) => dayOfYear(a.years[0]!.event.day) - dayOfYear(b.years[0]!.event.day) || a.name.localeCompare(b.name, 'pl'))
}
