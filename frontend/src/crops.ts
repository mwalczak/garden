import type { Bed, Crop, Garden, Plant, Stage } from './api'
import { toDay } from './dates'

export const BED_ICON = '🪴'
export const STAGES: Record<Stage, string> = { before: 'Przedplon', main: 'Plon główny', after: 'Poplon' }
/** For how many years before a crop the same species is pointed out. */
const REST_YEARS = 3
const SEASONS = ['zima', 'wiosna', 'lato', 'jesień']

const seasonOf = (day: string) => SEASONS[Math.floor((Number(day.slice(5, 7)) % 12) / 3)]!

/** The seasons a crop was in the bed, e.g. "wiosna–lato"; null when no day is known. */
export function seasonsOf({ grown_from, grown_to }: Pick<Crop, 'grown_from' | 'grown_to'>): string | null {
  const [first, last] = [grown_from ?? grown_to, grown_to ?? grown_from]
  if (!first || !last) return null
  const [a, b] = [seasonOf(first), seasonOf(last)]
  return a === b ? a : `${a}–${b}`
}

/** Null for what is over. */
export function stateOf(crop: Pick<Crop, 'grown_from' | 'grown_to' | 'year'>, now: string): 'planned' | 'growing' | null {
  if (crop.grown_from ? crop.grown_from > now : crop.year > Number(now.slice(0, 4))) return 'planned'
  if (crop.grown_to) return crop.grown_to >= now ? 'growing' : null
  return crop.year === Number(now.slice(0, 4)) ? 'growing' : null
}

/** The latest years before `year` in which the species grew in the bed, which crop rotation avoids. */
export function repeated(bed: Bed, crop: { id?: string; species_id: string; year: number }): number[] {
  const years = bed.crops.filter((c) => c.id !== crop.id && c.species_id === crop.species_id && c.year < crop.year && c.year >= crop.year - REST_YEARS).map((c) => c.year)
  return [...new Set(years)].sort((a, b) => b - a)
}

/** Plants of the plan and the archive that stand in the bed and aren't in its history, by species and the day of planting. */
export function plantsWithoutCrop(garden: Garden, bed: Bed): { species_id: string; count: number; grown_from: string | null; grown_to: string | null }[] {
  const { place } = bed
  if (!place) return []
  const inside = (p: Plant) => p.area_id === bed.area_id && p.x >= place.x && p.x <= place.x + place.width && p.y >= place.y && p.y <= place.y + place.height
  const groups = new Map<string, { species_id: string; count: number; grown_from: string | null; grown_to: string | null }>()
  for (const p of [...garden.plants, ...garden.archived_plants].filter(inside)) {
    const until = p.archived_at ? toDay(new Date(p.archived_at)) : null
    if (bed.crops.some((c) => c.species_id === p.species_id && (!p.planted_on || c.year === Number(p.planted_on.slice(0, 4)) || (c.grown_from !== null && c.grown_from === p.planted_on)))) continue
    const key = `${p.species_id} ${p.planted_on} ${until}`
    const group = groups.get(key)
    if (group) group.count++
    else groups.set(key, { species_id: p.species_id, count: 1, grown_from: p.planted_on, grown_to: until && p.planted_on && until < p.planted_on ? null : until })
  }
  return [...groups.values()].sort((a, b) => (b.grown_from ?? '').localeCompare(a.grown_from ?? ''))
}
