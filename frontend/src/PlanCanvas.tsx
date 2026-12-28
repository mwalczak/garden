import { type MouseEvent, type PointerEvent, useMemo, useRef, useState } from 'react'
import type { Area, Bed, CellPosition, Plant, Rect, Section, Species, Zone } from './api'
import { PLANT_KINDS, ZONES } from './labels'
import { rectangle, rectBetween, snap, strips } from './plan'
import { cellsOn, firstCell, outline, pieces, sectionAt, sectionColor, sectionName } from './sections'

/** Room for the ruler, in pixels. */
const MARGIN = 22
/** How far the pointer may wander during a click, in pixels. */
const CLICK_SLOP = 5

export type Tool = { type: 'select' } | { type: 'plant'; species: Species; spread: number } | { type: 'zone'; zone: Zone | null } | { type: 'bed' } | { type: 'section'; section: string | null }

type Point = { x: number; y: number }
type Drag =
  | { type: 'move'; plant: Plant; startX: number; startY: number; dx: number; dy: number; moved: boolean }
  | { type: 'paint'; from: CellPosition; to: CellPosition }
  /** The corners in metres. */
  | { type: 'bed'; from: Point; to: Point }

export function PlanCanvas({ area, plants, species, tool, scale, selected, highlighted, readOnly, beds, selectedBed, sections, selectedSection, onSelect, onSelectBed, onSelectSection, onDrawBed, onMove, onPlace, onPaint }: {
  area: Area
  plants: Plant[]
  species: Map<string, Species>
  tool: Tool
  /** Pixels per metre. */
  scale: number
  selected: string | null
  /** A species to point out. */
  highlighted: string | null
  /** Plants can be selected, but not moved. */
  readOnly: boolean
  beds: Bed[]
  selectedBed: string | null
  /** Those to show. */
  sections: Section[]
  selectedSection: string | null
  onSelect: (id: string | null) => void
  onSelectBed: (id: string | null) => void
  onSelectSection: (id: string | null) => void
  onDrawBed: (place: Rect) => void
  onMove: (plant: Plant, x: number, y: number) => void
  onPlace: (x: number, y: number) => void
  onPaint: (cells: CellPosition[]) => void
}) {
  const svg = useRef<SVGSVGElement>(null)
  /** Whether the click under way started on a plant; its events go to the whole plan, which captures the pointer. */
  const grabbed = useRef(false)
  const [drag, setDrag] = useState<Drag | null>(null)
  const [ghost, setGhost] = useState<{ x: number; y: number } | null>(null)
  const zoneStrips = useMemo(() => strips(area.zones), [area.zones])
  const marked = useMemo(
    () => sections.map((s) => ({ section: s, color: sectionColor(s), cells: cellsOn(s, area.id) })).filter((s) => s.cells.length > 0)
      .map((s) => ({ ...s, border: outline(s.cells, scale), starts: pieces(s.cells).map((p) => firstCell(p)!) })),
    [sections, area.id, scale],
  )
  // Small plants on top, so a tree never hides what grows under it.
  const ordered = useMemo(() => [...plants].sort((a, b) => b.spread - a.spread), [plants])

  /** The pointer's place in metres. */
  const at = (e: MouseEvent) => {
    const box = svg.current!.getBoundingClientRect()
    return { x: (e.clientX - box.left - MARGIN) / scale, y: (e.clientY - box.top - MARGIN) / scale }
  }
  /** The smallest one, as beds can be in one another. */
  const bedAt = ({ x, y }: Point) =>
    beds.filter(({ place: p }) => p && x >= p.x && x <= p.x + p.width && y >= p.y && y <= p.y + p.height)
      .sort((a, b) => a.place!.width * a.place!.height - b.place!.width * b.place!.height)[0]?.id ?? null
  const cellAt = (e: PointerEvent): CellPosition => {
    const { x, y } = at(e)
    const inside = (n: number, size: number) => Math.min(Math.max(Math.floor(n), 0), size - 1)
    return { row: inside(y, area.height), col: inside(x, area.width) }
  }
  const isInside = ({ x, y }: { x: number; y: number }) => x >= 0 && y >= 0 && x <= area.width && y <= area.height

  const down = (e: PointerEvent) => {
    if (e.button !== 0) return
    grabbed.current = tool.type === 'select' && (e.target as Element).closest('.plant') !== null
    if ((tool.type === 'zone' || tool.type === 'section') && isInside(at(e))) {
      svg.current!.setPointerCapture(e.pointerId)
      setDrag({ type: 'paint', from: cellAt(e), to: cellAt(e) })
    }
    if (tool.type === 'bed' && isInside(at(e))) {
      svg.current!.setPointerCapture(e.pointerId)
      setDrag({ type: 'bed', from: at(e), to: at(e) })
    }
  }
  const grab = (e: PointerEvent, plant: Plant) => {
    if (tool.type !== 'select' || e.button !== 0) return
    onSelect(plant.id)
    if (readOnly) return
    svg.current!.setPointerCapture(e.pointerId)
    const { x, y } = at(e)
    setDrag({ type: 'move', plant, startX: e.clientX, startY: e.clientY, dx: plant.x - x, dy: plant.y - y, moved: false })
    setGhost(null)
  }
  const move = (e: PointerEvent) => {
    if (drag?.type === 'paint') setDrag({ ...drag, to: cellAt(e) })
    else if (drag?.type === 'bed') setDrag({ ...drag, to: at(e) })
    else if (drag?.type === 'move') {
      const moved = drag.moved || Math.hypot(e.clientX - drag.startX, e.clientY - drag.startY) > CLICK_SLOP
      if (moved) {
        const { x, y } = at(e)
        setGhost(snap(x + drag.dx, y + drag.dy, drag.plant.spread, area))
        if (!drag.moved) setDrag({ ...drag, moved })
      }
    } else if (tool.type === 'plant' && e.pointerType === 'mouse') {
      const point = at(e)
      setGhost(isInside(point) ? snap(point.x, point.y, tool.spread, area) : null)
    }
  }
  const up = () => {
    if (drag?.type === 'paint') onPaint(rectangle(drag.from, drag.to))
    if (drag?.type === 'bed') {
      const place = rectBetween(drag.from, drag.to, area)
      if (place) onDrawBed(place)
      else onSelectBed(bedAt(drag.from))
    }
    if (drag?.type === 'move' && drag.moved && ghost && (ghost.x !== drag.plant.x || ghost.y !== drag.plant.y)) {
      onMove(drag.plant, ghost.x, ghost.y)
    }
    if (drag) setGhost(null)
    setDrag(null)
  }
  const cancel = () => {
    setDrag(null)
    setGhost(null)
  }
  const click = (e: MouseEvent) => {
    if (tool.type === 'plant') {
      const point = at(e)
      if (!isInside(point)) return
      const { x, y } = snap(point.x, point.y, tool.spread, area)
      onPlace(x, y)
    } else if (tool.type === 'select' && !grabbed.current) {
      onSelect(null)
      onSelectBed(bedAt(at(e)))
      onSelectSection(sectionAt(sections, area.id, at(e))?.id ?? null)
    }
  }

  const [width, height] = [area.width * scale, area.height * scale]
  const lines = (count: number) => Array.from({ length: count - 1 }, (_, i) => i + 1)
  const ruler = (count: number) => Array.from({ length: count }, (_, i) => i + 1).filter((n) => scale >= 22 || n % 5 === 0 || n === 1)
  const drawn = drag?.type === 'bed' ? rectBetween(drag.from, drag.to, area) : null
  const brush = drag?.type === 'paint' ? drag : null
  const brushSection = tool.type === 'section' && sections.find((s) => s.id === tool.section)

  return (
    <svg
      ref={svg}
      className={`plan tool-${tool.type}${readOnly ? ' read-only' : ''}`}
      width={width + 2 * MARGIN}
      height={height + 2 * MARGIN}
      role="img"
      aria-label={`Plan: ${area.name}, ${area.width} na ${area.height} metrów`}
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={up}
      onPointerCancel={cancel}
      onPointerLeave={() => !drag && setGhost(null)}
      onClick={(e) => click(e)}
    >
      <defs>
        <pattern id="hatch" width="8" height="8" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
          <rect width="3" height="8" fill="#00000018" />
        </pattern>
      </defs>
      <g className="ruler">
        {ruler(area.width).map((n) => <text key={n} x={MARGIN + (n - 0.5) * scale} y={MARGIN - 8}>{n}</text>)}
        {ruler(area.height).map((n) => <text key={n} x={MARGIN / 2 - 1} y={MARGIN + (n - 0.5) * scale + 3.5}>{n}</text>)}
      </g>
      <g transform={`translate(${MARGIN} ${MARGIN})`}>
        <rect width={width} height={height} className="ground" />
        {zoneStrips.map((s) => (
          <g key={`${s.row}-${s.col}`}>
            <rect x={s.col * scale} y={s.row * scale} width={s.length * scale + 0.5} height={scale + 0.5} fill={ZONES[s.zone].color} />
            {s.zone === 'disabled' && (
              <rect x={s.col * scale} y={s.row * scale} width={s.length * scale} height={scale} fill="url(#hatch)" />
            )}
          </g>
        ))}
        <path
          className="grid"
          d={lines(area.width).map((x) => `M${x * scale} 0V${height}`).join('') + lines(area.height).map((y) => `M0 ${y * scale}H${width}`).join('')}
        />
        <rect width={width} height={height} className="edge" />
        {marked.map(({ section, color, cells, border }) => (
          <g key={section.id} className={`section${section.id === selectedSection ? ' selected' : ''}`}>
            <path fill={color} d={cells.map((c) => `M${c.col * scale} ${c.row * scale}h${scale}v${scale}h${-scale}z`).join('')} />
            <path className="border" stroke={color} d={border} />
          </g>
        ))}
        {brush && (
          <rect
            className="brush"
            x={Math.min(brush.from.col, brush.to.col) * scale}
            y={Math.min(brush.from.row, brush.to.row) * scale}
            width={(Math.abs(brush.from.col - brush.to.col) + 1) * scale}
            height={(Math.abs(brush.from.row - brush.to.row) + 1) * scale}
            fill={tool.type === 'zone' && tool.zone ? ZONES[tool.zone].color : brushSection ? sectionColor(brushSection) : '#fff'}
          />
        )}
        {beds.map((b) => b.place && (
          <g key={b.id} className={`bed${b.id === selectedBed ? ' selected' : ''}`}>
            {['around', undefined].map((name) => b.place && (
              <rect key={name ?? 'edge'} className={name} x={b.place.x * scale} y={b.place.y * scale} width={b.place.width * scale} height={b.place.height * scale} rx="3" />
            ))}
          </g>
        ))}
        {drawn && <rect className="brush" x={drawn.x * scale} y={drawn.y * scale} width={drawn.width * scale} height={drawn.height * scale} fill="#fff" />}
        {ordered.map((p) => {
          const kind = species.get(p.species_id)
          if (!kind) return null
          const place = drag?.type === 'move' && drag.plant.id === p.id && ghost ? ghost : p
          const classes = ['plant', p.id === selected && 'selected', p.species_id === highlighted && 'highlighted']
          return (
            <g
              key={p.id}
              className={classes.filter(Boolean).join(' ')}
              transform={`translate(${place.x * scale} ${place.y * scale})`}
              onPointerDown={(e) => grab(e, p)}
            >
              <title>{kind.name}{(p.plant_count ?? 0) > 1 && `, roślin: ${p.plant_count}`}</title>
              <PlantMark species={kind} size={p.spread * scale} />
              {(p.plant_count ?? 0) > 1 && <PlantCount count={p.plant_count!} size={p.spread * scale} />}
            </g>
          )
        })}
        {beds.map((b) => b.place && <text key={b.id} className="bed-name" x={(b.place.x + b.place.width / 2) * scale} y={b.place.y * scale - 3}>{b.name}</text>)}
        {/* Only numbers, so that nothing hides the plants; the names are under the plan. */}
        {marked.map(({ section, color, starts }) => starts.map((c) => {
          const width = Math.max(17, `${section.number}`.length * 7 + 8)
          return (
            <g key={`${section.id}-${c.row}-${c.col}`} className="section-number" transform={`translate(${c.col * scale + 2} ${c.row * scale + 2})`}>
              <title>{sectionName(section)}</title>
              <rect width={width} height="17" rx="8.5" fill={color} />
              <text x={width / 2} y="12.5">{section.number}</text>
            </g>
          )
        }))}
        {tool.type === 'plant' && ghost && (
          <g className="ghost" transform={`translate(${ghost.x * scale} ${ghost.y * scale})`}>
            <PlantMark species={tool.species} size={tool.spread * scale} />
          </g>
        )}
      </g>
    </svg>
  )
}

/** How many plants a mark stands for, at its lower right edge. */
function PlantCount({ count, size }: { count: number; size: number }) {
  const width = Math.max(17, `${count}`.length * 7 + 8)
  const edge = Math.max(size * 0.46, 7) * 0.7
  return (
    <g className="plant-count" transform={`translate(${edge - 8.5} ${edge - 8.5})`}>
      <rect width={width} height="17" rx="8.5" />
      <text x={width / 2} y="12.5">{count}</text>
    </g>
  )
}

function PlantMark({ species, size }: { species: Species; size: number }) {
  const color = PLANT_KINDS[species.kind].color
  return (
    <>
      <circle r={size * 0.46} fill="#fffdf6" fillOpacity={0.82} stroke={color} strokeWidth={Math.max(1.2, Math.min(size * 0.05, 3))} />
      <text fontSize={Math.min(size * 0.58, 44)} dy="0.36em">{species.emoji}</text>
    </>
  )
}
