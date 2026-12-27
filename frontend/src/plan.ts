import type { Cell, CellPosition, Rect, Zone } from './api'

const clamp = (n: number, min: number, max: number) => Math.min(Math.max(n, min), max)

/**
 * Where a plant dropped at a point (in metres) lands. Plants of a metre or more snap to half metres, so they can fill
 * a square or straddle two; smaller ones to quarters, so four fit in a square.
 */
export function snap(x: number, y: number, spread: number, area: { width: number; height: number }) {
  const step = spread >= 1 ? 0.5 : 0.25
  const to = (n: number, max: number) => {
    const edge = Math.min(spread / 2, max / 2)
    return clamp(Math.round(n / step) * step, Math.ceil(edge / step) * step, max - Math.ceil(edge / step) * step)
  }
  return { x: to(x, area.width), y: to(y, area.height) }
}

/** Beds are drawn by quarters of a metre; their exact size can be typed in. */
const BED_STEP = 0.25

/** The rectangle between two points in metres, within the area; null when it is too small to be meant. */
export function rectBetween(a: { x: number; y: number }, b: { x: number; y: number }, area: { width: number; height: number }): Rect | null {
  const side = (from: number, to: number, max: number) => {
    const [start, end] = [Math.min(from, to), Math.max(from, to)].map((n) => clamp(Math.round(n / BED_STEP) * BED_STEP, 0, max))
    return [start!, end! - start!] as const
  }
  const [x, width] = side(a.x, b.x, area.width)
  const [y, height] = side(a.y, b.y, area.height)
  return width > 0 && height > 0 ? { x, y, width, height } : null
}

/** The cells of the rectangle between two corners. */
export function rectangle(a: CellPosition, b: CellPosition): CellPosition[] {
  const cells: CellPosition[] = []
  for (let row = Math.min(a.row, b.row); row <= Math.max(a.row, b.row); row++)
    for (let col = Math.min(a.col, b.col); col <= Math.max(a.col, b.col); col++) cells.push({ row, col })
  return cells
}

export function paintCells(zones: Cell[], painted: CellPosition[], zone: Zone | null): Cell[] {
  const key = (c: CellPosition) => `${c.row}-${c.col}`
  const changed = new Set(painted.map(key))
  const kept = zones.filter((c) => !changed.has(key(c)))
  return zone === null ? kept : [...kept, ...painted.map((c) => ({ ...c, zone }))]
}

/** Cells by what was on them, for putting it back. */
export function cellsBy<T>(cells: CellPosition[], what: (cell: CellPosition) => T): Map<T, CellPosition[]> {
  const groups = new Map<T, CellPosition[]>()
  for (const cell of cells) groups.set(what(cell), [...(groups.get(what(cell)) ?? []), cell])
  return groups
}

export interface Strip { row: number; col: number; length: number; zone: Zone }

/** Joins neighbouring cells of a row with the same zone, so the plan draws tens of shapes instead of hundreds. */
export function strips(zones: Cell[]): Strip[] {
  const sorted = [...zones].sort((a, b) => a.row - b.row || a.col - b.col)
  const out: Strip[] = []
  for (const { row, col, zone } of sorted) {
    const last = out.at(-1)
    if (last && last.row === row && last.zone === zone && last.col + last.length === col) last.length++
    else out.push({ row, col, length: 1, zone })
  }
  return out
}
