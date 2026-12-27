import type { CellPosition, Garden, Plant, Section, Species } from './api'
import { findPlant } from './health'

const COLORS = ['#c2410c', '#1d4ed8', '#7e22ce', '#0f766e', '#be185d', '#a16207', '#0369a1', '#4d7c0f']
export const sectionColor = ({ number }: Pick<Section, 'number'>) => COLORS[(number - 1) % COLORS.length]!

/** E.g. "1. Warzywnik", or "Strefa 2" for one without a name. */
export const sectionName = ({ number, name }: Pick<Section, 'number' | 'name'>) => (name ? `${number}. ${name}` : `Strefa ${number}`)

export const cellsOn = (section: Section, areaId: string): CellPosition[] => section.places.find((p) => p.area_id === areaId)?.cells ?? []

/** The section of a point in metres on an area. */
export const sectionAt = (sections: Section[], areaId: string, { x, y }: { x: number; y: number }): Section | undefined =>
  sections.find((s) => cellsOn(s, areaId).some((c) => c.row === Math.floor(y) && c.col === Math.floor(x)))

/** The section a plant on the plan stands in. */
export const sectionOf = (garden: Garden, plant: Plant | undefined) =>
  plant && !plant.archived_at ? sectionAt(garden.sections, plant.area_id, plant) : undefined

/** The sections a species grows in, by number: where its plants stand, and where it was put without a place on the plan. */
export function sectionsOf(garden: Garden, species: Pick<Species, 'id' | 'section_ids'>): Section[] {
  const ids = new Set([...species.section_ids, ...garden.plants.filter((p) => p.species_id === species.id).map((p) => sectionOf(garden, p)?.id)])
  return garden.sections.filter((s) => ids.has(s.id))
}

/** How many plants of a species grow in a section, or null when nobody said. The marks on the plan don't tell. */
export const knownPlants = (species: Pick<Species, 'plant_counts'> | undefined, sectionId: string): number | null =>
  species?.plant_counts.find((c) => c.section_id === sectionId)?.count ?? null

export const plantsIn = (garden: Garden, section: Section) => garden.plants.filter((p) => sectionOf(garden, p)?.id === section.id)

/** The garden without a plant, whose species stays in the section it stood in, as in the API. */
export function withoutPlant(garden: Garden, id: string): Garden {
  const plant = garden.plants.find((p) => p.id === id)
  const section = sectionOf(garden, plant)?.id
  return {
    ...garden,
    plants: garden.plants.filter((p) => p.id !== id),
    species: garden.species.map((s) => (section && s.id === plant?.species_id && !s.section_ids.includes(section) ? { ...s, section_ids: [...s.section_ids, section] } : s)),
  }
}

/** The section of a photo once another plant was chosen for it; what the user picked stays when the plant suggests nothing. */
export function suggestedSection(garden: Garden, section: string | null, before: string | null | undefined, now: string | null | undefined): string | null {
  const of = (plant: string | null | undefined) => sectionOf(garden, findPlant(garden, plant ?? null))?.id ?? null
  return of(now) ?? (section === of(before) ? null : section)
}

const key = (c: CellPosition) => `${c.row}-${c.col}`

/** The sections after these cells were put in one of them, or taken out of any (null). */
export function markCells(sections: Section[], areaId: string, marked: CellPosition[], id: string | null): Section[] {
  const changed = new Set(marked.map(key))
  return sections.map((s) => {
    const cells = [...cellsOn(s, areaId).filter((c) => !changed.has(key(c))), ...(s.id === id ? marked : [])]
    const others = s.places.filter((p) => p.area_id !== areaId)
    return { ...s, places: cells.length > 0 ? [...others, { area_id: areaId, cells }] : others }
  })
}

/** The border around cells, as the path of an SVG with this many pixels per metre. */
export function outline(cells: CellPosition[], scale: number): string {
  const inside = new Set(cells.map(key))
  const free = (row: number, col: number) => !inside.has(key({ row, col }))
  return cells.map(({ row, col }) => {
    const [x, y] = [col * scale, row * scale]
    return (free(row - 1, col) ? `M${x} ${y}h${scale}` : '') + (free(row + 1, col) ? `M${x} ${y + scale}h${scale}` : '')
      + (free(row, col - 1) ? `M${x} ${y}v${scale}` : '') + (free(row, col + 1) ? `M${x + scale} ${y}v${scale}` : '')
  }).join('')
}

/** The groups of cells that touch by a side, each to be numbered on the plan. */
export function pieces(cells: CellPosition[]): CellPosition[][] {
  const left = new Map(cells.map((c) => [key(c), c]))
  const groups: CellPosition[][] = []
  for (const cell of cells) {
    if (!left.delete(key(cell))) continue
    const piece = [cell]
    // Grows as it goes.
    for (const { row, col } of piece) {
      for (const next of [{ row: row - 1, col }, { row: row + 1, col }, { row, col: col - 1 }, { row, col: col + 1 }]) {
        if (left.delete(key(next))) piece.push(next)
      }
    }
    groups.push(piece)
  }
  return groups
}

/** The leftmost cell of the highest row, where the number is written. */
export const firstCell = (cells: CellPosition[]) => cells.reduce<CellPosition | null>((a, c) => (!a || c.row < a.row || (c.row === a.row && c.col < a.col) ? c : a), null)
