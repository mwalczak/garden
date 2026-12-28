import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { Bed, CellPosition, NewSpecies, NewTask, PhotoLinks, Plant, Species, Zone } from '../api'
import { BedDetails, BedDialog, useBeds } from '../Beds'
import { BED_ICON } from '../crops'
import { fullDay, today } from '../dates'
import { useGarden } from '../garden'
import { checkArchive } from '../health'
import { keys, PLANT_KINDS, markCount, ZONES } from '../labels'
import { cellsBy, paintCells } from '../plan'
import { PlanCanvas, type Tool } from '../PlanCanvas'
import { useSendPhotos } from '../Photos'
import { SectionDetails, SectionPalette, SectionsLegend } from '../Sections'
import { cellsOn, markCells, sectionName, sectionOf, withoutPlant } from '../sections'
import { SpeciesForm } from '../SpeciesForm'
import { TaskForm } from '../TaskForm'
import { ConfirmButton, Dialog, Field, useAction, useToast } from '../ui'

const MIN_SCALE = 14
const MAX_SCALE = 90
/** A change of the plan that can be taken back. */
interface Change {
  area: string
  /** The bed it is about, if any: nothing can be taken back once it is deleted. */
  bed?: string
  /** Shows the plan without the change. */
  show: () => void
  save: () => Promise<unknown>
}

/** Whether this browser hides the sections on the plan. */
const HIDDEN_KEY = 'garden.sections-hidden'

export function PlanPage() {
  const { garden, change, reload, calls, readOnly } = useGarden()
  const { run } = useAction()
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const highlighted = params.get('gatunek')
  const [areaId, setAreaId] = useState(
    () => garden.plants.find((p) => p.species_id === highlighted)?.area_id ?? garden.areas[0]?.id,
  )
  const [tool, setTool] = useState<Tool>({ type: params.get('narzedzie') === 'grzadki' && !readOnly ? 'bed' : 'select' })
  const [allBeds, setBeds] = useBeds()
  const [selectedBed, setSelectedBed] = useState<string | null>(null)
  const [selectedSection, setSelectedSection] = useState<string | null>(null)
  const [hidden, setHidden] = useState(() => localStorage.getItem(HIDDEN_KEY) !== null)
  const [changingBed, setChangingBed] = useState<(Partial<Bed> & { area_id: string }) | null>(null)
  const [plantedOn, setPlantedOn] = useState<string>(today())
  const [selected, setSelected] = useState<string | null>(null)
  const [zoom, setZoom] = useState<number | null>(null)
  const [available, setAvailable] = useState(0)
  const board = useRef<HTMLDivElement>(null)
  const [changes, setChanges] = useState<Change[]>([])
  /** Changes are saved one after another, so that taking one back never overtakes it. */
  const saving = useRef<Promise<unknown>>(Promise.resolve())

  const area = garden.areas.find((a) => a.id === areaId) ?? garden.areas[0]
  const plants = useMemo(() => garden.plants.filter((p) => p.area_id === area?.id), [garden.plants, area?.id])
  const species = useMemo(() => new Map(garden.species.map((s) => [s.id, s])), [garden.species])
  const growing = garden.species.filter((s) => !s.archived_at)
  const plant = plants.find((p) => p.id === selected)
  const beds = allBeds.filter((b) => b.area_id === area?.id)
  const bed = beds.find((b) => b.id === selectedBed)
  const shownSections = hidden && tool.type !== 'section' ? [] : garden.sections
  const section = garden.sections.find((s) => s.id === selectedSection)

  useLayoutEffect(() => {
    const element = board.current
    if (!element) return
    const observer = new ResizeObserver(() => setAvailable(element.clientWidth))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  useEffect(() => {
    const escape = (e: KeyboardEvent) => {
      if (e.key !== 'Escape' || document.querySelector('dialog[open]')) return
      setTool({ type: 'select' })
      setSelected(null)
      setSelectedBed(null)
      setSelectedSection(null)
    }
    window.addEventListener('keydown', escape)
    return () => window.removeEventListener('keydown', escape)
  }, [])

  if (!area) {
    return (
      <div className="empty" ref={board}>
        <p>Ten ogród nie ma jeszcze żadnej części do rozrysowania.</p>
        {!readOnly && <Link className="button primary" to="ustawienia">Dodaj część ogrodu</Link>}
      </div>
    )
  }

  /** Saves a change already shown on screen; when that fails, shows the saved state again. */
  const save = async (action: () => Promise<unknown>) => {
    const saved = saving.current.then(() => run(action))
    saving.current = saved
    if (await saved) return
    setChanges([])
    await reload()
  }
  const remember = (change: Change) => setChanges((all) => [...all, change])
  const undo = () => {
    const last = changes.at(-1)
    if (!last) return
    setChanges((all) => all.slice(0, -1))
    if (last.area !== area.id) {
      setAreaId(last.area)
      setSelected(null)
    }
    last.show()
    void save(last.save)
  }
  const updatePlant = (id: string, body: Partial<Plant>) => {
    const before = garden.plants.find((p) => p.id === id)
    // Its place and size; the rest isn't of the plan.
    if (before && ('x' in body || 'spread' in body)) {
      const { x, y, spread } = before
      remember({
        area: before.area_id,
        show: () => change((g) => ({ ...g, plants: g.plants.map((p) => (p.id === id ? { ...p, x, y, spread } : p)) })),
        save: () => calls.updatePlant(id, { x, y, spread }),
      })
    }
    change((g) => ({ ...g, plants: g.plants.map((p) => (p.id === id ? { ...p, ...body } : p)) }))
    void save(() => calls.updatePlant(id, body))
  }
  const archivePlant = (plant: Plant) => {
    const archived = { ...plant, archived_at: new Date().toISOString() }
    change((g) => ({ ...g, plants: g.plants.filter((p) => p.id !== plant.id), archived_plants: [...g.archived_plants, archived] }))
    remember({
      area: plant.area_id,
      show: () => change((g) => ({ ...g, plants: [...g.plants, plant], archived_plants: g.archived_plants.filter((p) => p.id !== plant.id) })),
      save: () => calls.archivePlants([plant.id], false),
    })
    void save(async () => {
      await calls.archivePlants([plant.id], true)
      toast('Przeniesiono do archiwum. Znajdziesz ją w zakładce Rośliny.')
    })
  }
  const removePlant = (plant: Plant) => {
    const { id } = plant
    change((g) => withoutPlant(g, id))
    remember({
      area: plant.area_id,
      show: () => change((g) => ({ ...g, plants: [...g.plants, plant] })),
      save: async () => {
        await calls.restorePlant(id)
        await reload()
      },
    })
    void save(() => calls.deletePlant(id))
  }
  const place = (x: number, y: number) => {
    if (tool.type !== 'plant') return
    const body = {
      area_id: area.id, species_id: tool.species.id, x, y, spread: tool.spread, planted_on: plantedOn || null, notes: null, plant_count: null,
    }
    void run(async () => {
      const created = await calls.createPlant(body)
      change((g) => ({ ...g, plants: [...g.plants, created] }))
      const { section_ids } = tool.species
      remember({
        area: area.id,
        show: () => change((g) => ({ ...g, plants: g.plants.filter((p) => p.id !== created.id) })),
        save: async () => {
          await calls.deletePlant(created.id)
          // Deleting a plant leaves its species in the section it stood in, where it may not have been before.
          await calls.updateSpecies(created.species_id, { section_ids })
        },
      })
    })
  }
  const toggleSections = () => {
    if (hidden) localStorage.removeItem(HIDDEN_KEY)
    else localStorage.setItem(HIDDEN_KEY, '1')
    setHidden(!hidden)
    setSelectedSection(null)
  }
  const paint = (cells: CellPosition[]) => {
    if (tool.type === 'section') {
      const id = tool.section
      if (id === null && garden.sections.length === 0) return toast('Najpierw dodaj strefę.')
      const before = cellsBy(cells, (c) => garden.sections.find((s) => cellsOn(s, area.id).some((o) => o.row === c.row && o.col === c.col))?.id ?? null)
      change((g) => ({ ...g, sections: markCells(g.sections, area.id, cells, id) }))
      remember({
        area: area.id,
        show: () => change((g) => ({ ...g, sections: [...before].reduce((all, [was, on]) => markCells(all, area.id, on, was), g.sections) })),
        save: async () => {
          for (const [was, on] of before) await calls.markSection(area.id, was, on)
        },
      })
      void save(() => calls.markSection(area.id, id, cells))
    }
    if (tool.type !== 'zone') return
    const { zone } = tool
    const before = cellsBy(cells, (c) => area.zones.find((o) => o.row === c.row && o.col === c.col)?.zone ?? null)
    const shown = (cells: CellPosition[], zone: Zone | null) => change((g) => ({
      ...g,
      areas: g.areas.map((a) => (a.id === area.id ? { ...a, zones: paintCells(a.zones, cells, zone) } : a)),
    }))
    shown(cells, zone)
    remember({
      area: area.id,
      show: () => before.forEach(shown),
      save: async () => {
        for (const [was, on] of before) await calls.paint(area.id, was, on)
      },
    })
    void save(() => calls.paint(area.id, zone, cells))
  }

  // 44 px of ruler and 2 of the border's rounding.
  const fit = Math.min(Math.max((available - 46) / area.width, MIN_SCALE), 60)
  const scale = zoom ?? fit
  const zoomBy = (factor: number) => setZoom(Math.min(Math.max(scale * factor, MIN_SCALE), MAX_SCALE))
  const pointed = highlighted ? species.get(highlighted) : undefined

  return (
    <main className="plan-page">
      <section className="board">
        <div className="board-bar">
          <div className="areas" role="group" aria-label="Część ogrodu">
            {garden.areas.map((a) => (
              <button
                key={a.id}
                aria-pressed={a.id === area.id}
                onClick={() => {
                  setAreaId(a.id)
                  setSelected(null)
                  setZoom(null)
                }}
              >
                {a.name} <small>{a.width} × {a.height} m</small>
              </button>
            ))}
          </div>
          {!readOnly && <button className="undo" disabled={changes.length === 0} onClick={undo}>↶ Cofnij</button>}
          {garden.sections.length > 0 && (
            <label className="check"><input type="checkbox" checked={!hidden} onChange={toggleSections} /> Pokaż strefy</label>
          )}
          <div className="zoom" role="group" aria-label="Powiększenie">
            <button aria-label="Pomniejsz" onClick={() => zoomBy(1 / 1.25)}>−</button>
            <button onClick={() => setZoom(null)}>Dopasuj</button>
            <button aria-label="Powiększ" onClick={() => zoomBy(1.25)}>+</button>
          </div>
        </div>
        {pointed && (
          <p className="pointed">
            Zaznaczone na planie: {pointed.emoji} {pointed.name}
            {!readOnly && <Link to={`zdjecia?gatunek=${pointed.id}`}>Galeria</Link>}
            <button className="quiet" onClick={() => setParams({}, { replace: true })}>Wyczyść</button>
          </p>
        )}
        <div className="scroller" ref={board}>
          {available > 0 && (
            <PlanCanvas
              area={area}
              plants={plants}
              species={species}
              tool={tool}
              scale={scale}
              selected={selected}
              highlighted={highlighted}
              readOnly={readOnly}
              beds={beds}
              selectedBed={selectedBed}
              sections={shownSections}
              selectedSection={selectedSection}
              onSelect={(id) => {
                setSelected(id)
                setSelectedBed(null)
                setSelectedSection(null)
              }}
              onSelectSection={setSelectedSection}
              onSelectBed={setSelectedBed}
              onDrawBed={(place) => setChangingBed({ area_id: area.id, place })}
              onMove={(p, x, y) => updatePlant(p.id, { x, y })}
              onPlace={place}
              onPaint={paint}
            />
          )}
        </div>
        <SectionsLegend sections={shownSections} areaId={area.id} selected={tool.type === 'section' ? tool.section : selectedSection} onPick={(id) => {
          if (tool.type === 'section') return setTool({ type: 'section', section: id })
          setTool({ type: 'select' })
          setSelected(null)
          setSelectedBed(null)
          setSelectedSection(id)
        }} />
        <p className="hint">{readOnly ? 'Kliknij roślinę, żeby zobaczyć szczegóły.' : hint(tool, plants.length)}</p>
      </section>

      <aside className="tools">
        {!readOnly && <div className="modes" role="group" aria-label="Narzędzie">
          <button aria-pressed={tool.type === 'select'} onClick={() => setTool({ type: 'select' })}>Wybierz</button>
          <button
            aria-pressed={tool.type === 'plant'}
            disabled={growing.length === 0}
            onClick={() => {
              setSelected(null)
              setTool({ type: 'plant', species: growing[0]!, spread: 1 })
            }}
          >
            Sadź
          </button>
          <button
            aria-pressed={tool.type === 'zone'}
            onClick={() => {
              setSelected(null)
              setTool({ type: 'zone', zone: 'grass' })
            }}
          >
            Maluj teren
          </button>
          <button
            aria-pressed={tool.type === 'bed'}
            onClick={() => {
              setSelected(null)
              setTool({ type: 'bed' })
            }}
          >
            Grządki
          </button>
          <button
            aria-pressed={tool.type === 'section'}
            onClick={() => {
              setSelected(null)
              setTool({ type: 'section', section: section?.id ?? garden.sections[0]?.id ?? null })
            }}
          >
            Strefy
          </button>
        </div>}
        {tool.type === 'zone' && <ZonePalette zone={tool.zone} onPick={(zone) => setTool({ type: 'zone', zone })} />}
        {tool.type === 'section' && <SectionPalette section={tool.section} onPick={(id) => setTool({ type: 'section', section: id })} />}
        {tool.type === 'plant' && (
          <PlantPalette
            tool={tool}
            plantedOn={plantedOn}
            onPlantedOn={setPlantedOn}
            onChange={(next) => setTool({ ...tool, ...next })}
          />
        )}
        {tool.type === 'bed' && !bed && <BedPalette beds={allBeds} onPick={(b) => {
          setAreaId(b.area_id)
          setSelectedBed(b.id)
        }} />}
        {bed && !plant && (tool.type === 'bed' || tool.type === 'select') && (
          <BedDetails
            bed={bed}
            onChange={() => setChangingBed(bed)}
            onRemove={() => run(async () => {
              await calls.deleteBed(bed.id)
              setBeds((all) => all.filter((b) => b.id !== bed.id))
              setChanges((all) => all.filter((c) => c.bed !== bed.id))
            })}
          />
        )}
        {section && !plant && tool.type === 'select' && (
          <SectionDetails
            section={section}
            onMark={() => setTool({ type: 'section', section: section.id })}
            onPick={(p) => {
              setAreaId(p.area_id)
              setSelected(p.id)
            }}
          />
        )}
        {tool.type === 'select' && !((bed || section) && !plant) &&
          (plant && readOnly ? (
            <PlantFacts plant={plant} species={species.get(plant.species_id)} />
          ) : plant ? (
            <PlantDetails
              key={plant.id}
              plant={plant}
              onUpdate={(b) => updatePlant(plant.id, b)}
              onArchive={() => archivePlant(plant)}
              onRemove={() => removePlant(plant)}
              onSection={(id) => {
                setSelected(null)
                setSelectedSection(id)
              }}
            />
          ) : (
            <Inventory
              plants={plants}
              highlighted={highlighted}
              onPick={(id) => setParams(id === highlighted ? {} : { gatunek: id }, { replace: true })}
            />
          ))}
      </aside>
      {changingBed && (
        <BedDialog
          bed={changingBed}
          unmarked={changingBed.id ? [] : allBeds.filter((b) => !b.place)}
          onClose={() => setChangingBed(null)}
          onSaved={(saved) => {
            const before = allBeds.find((b) => b.id === saved.id)
            remember({
              area: before?.place ? before.area_id : saved.area_id,
              bed: saved.id,
              show: () => setBeds((all) => all.flatMap((b) => (b.id !== saved.id ? [b] : before ? [before] : []))),
              save: () => (before ? calls.updateBed(saved.id, { name: before.name, area_id: before.area_id, place: before.place }) : calls.deleteBed(saved.id)),
            })
            setBeds((all) => [...all.filter((b) => b.id !== saved.id), saved])
            setChangingBed(null)
            setSelectedBed(saved.id)
          }}
        />
      )}
    </main>
  )
}

function hint(tool: Tool, plants: number): string {
  if (tool.type === 'bed') return 'Przeciągnij prostokąt w miejscu skrzyni lub grządki i nadaj jej nazwę. Kliknij istniejącą, żeby ją zmienić.'
  if (tool.type === 'section') return 'Kliknij pole albo przeciągnij, żeby dodać prostokąt do strefy. Z kilku prostokątów ułożysz dowolny kształt. Teren i rośliny się nie zmienią.'
  if (tool.type === 'zone') return 'Kliknij pole albo przeciągnij, żeby zamalować prostokąt. Jedno pole to 1 × 1 m.'
  if (tool.type === 'plant') return 'Kliknij miejsce na planie, żeby posadzić. Esc kończy sadzenie.'
  return plants > 0 ? 'Kliknij roślinę, żeby zobaczyć szczegóły. Przeciągnij, żeby ją przesunąć.' : 'Zacznij od „Maluj teren”, a potem wybierz „Sadź”.'
}

/** The beds of the garden; those not on the plan yet can be drawn. */
function BedPalette({ beds, onPick }: { beds: Bed[]; onPick: (bed: Bed) => void }) {
  const unmarked = beds.filter((b) => !b.place)
  return (
    <>
      <h2>Skrzynie i grządki</h2>
      {beds.length === 0 && <p className="hint">Nie ma jeszcze żadnej. Narysuj pierwszą na planie.</p>}
      <div className="species" role="group" aria-label="Skrzynie i grządki">
        {beds.filter((b) => b.place).map((b) => <button key={b.id} onClick={() => onPick(b)}><span>{BED_ICON}</span> {b.name}</button>)}
      </div>
      {unmarked.length > 0 && <p className="hint">Do zaznaczenia na planie: {unmarked.map((b) => b.name).join(', ')}. Narysuj miejsce i wybierz je z listy.</p>}
    </>
  )
}

function ZonePalette({ zone, onPick }: { zone: Zone | null; onPick: (zone: Zone | null) => void }) {
  return (
    <div className="zones" role="group" aria-label="Rodzaj terenu">
      {keys(ZONES).map((z) => (
        <button key={z} aria-pressed={z === zone} onClick={() => onPick(z)}>
          <i style={{ background: ZONES[z].color }} /> {ZONES[z].label}
        </button>
      ))}
      <button aria-pressed={zone === null} onClick={() => onPick(null)}><i className="none" /> Gumka</button>
    </div>
  )
}

const SPREADS: [number, string][] = [
  [0.5, 'Mała, 0,5 m'],
  [1, 'Średnia, 1 m'],
  [2, 'Duża, 2 m'],
  [3, 'Bardzo duża, 3 m'],
]

function PlantPalette({ tool, plantedOn, onPlantedOn, onChange }: {
  tool: Extract<Tool, { type: 'plant' }>
  plantedOn: string
  onPlantedOn: (day: string) => void
  onChange: (tool: { species?: Species; spread?: number }) => void
}) {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const [search, setSearch] = useState('')
  const [adding, setAdding] = useState(false)
  const found = garden.species.filter((s) => !s.archived_at && s.name.toLocaleLowerCase('pl').includes(search.trim().toLocaleLowerCase('pl')))

  const add = (body: NewSpecies) =>
    run(async () => {
      checkArchive(garden, body.name)
      const created = await calls.createSpecies(body)
      change((g) => ({ ...g, species: [...g.species, created].sort((a, b) => a.name.localeCompare(b.name, 'pl')) }))
      onChange({ species: created })
      setAdding(false)
      setSearch('')
    })
  return (
    <>
      <div className="row">
        <Field label="Rozmiar">
          <select value={tool.spread} onChange={(e) => onChange({ spread: Number(e.target.value) })}>
            {SPREADS.map(([m, label]) => <option key={m} value={m}>{label}</option>)}
          </select>
        </Field>
        <Field label="Posadzone">
          <input type="date" value={plantedOn} onChange={(e) => onPlantedOn(e.target.value)} />
        </Field>
      </div>
      <input type="search" aria-label="Szukaj rośliny" placeholder="Szukaj rośliny" value={search} onChange={(e) => setSearch(e.target.value)} />
      <div className="species" role="group" aria-label="Roślina">
        {found.map((s) => (
          <button key={s.id} aria-pressed={s.id === tool.species.id} onClick={() => onChange({ species: s })}>
            <span>{s.emoji}</span> {s.name}
          </button>
        ))}
        {found.length === 0 && <p className="hint">Nie ma takiej rośliny na liście.</p>}
      </div>
      <button onClick={() => setAdding(true)}>Nowa roślina na liście</button>
      {adding && (
        <Dialog title="Nowa roślina" onClose={() => setAdding(false)}>
          <SpeciesForm initial={{ name: search.trim(), emoji: '🌱', kind: 'flower', notes: null }} submitLabel="Dodaj do listy" busy={busy} onSubmit={add} />
        </Dialog>
      )}
    </>
  )
}

function PlantDetails({ plant, onUpdate, onArchive, onRemove, onSection }: {
  plant: Plant
  onUpdate: (body: Partial<Plant>) => void
  onArchive: () => void
  onRemove: () => void
  onSection: (id: string) => void
}) {
  const { garden, calls } = useGarden()
  const { busy, run } = useAction()
  const toast = useToast()
  const [notes, setNotes] = useState(plant.notes ?? '')
  const [count, setCount] = useState(plant.plant_count?.toString() ?? '')
  const sendPhotos = useSendPhotos()
  const [planning, setPlanning] = useState(false)
  const species = garden.species.find((s) => s.id === plant.species_id)
  const section = sectionOf(garden, plant)
  const spreads = SPREADS.some(([m]) => m === plant.spread) ? SPREADS : [...SPREADS, [plant.spread, `${plant.spread} m`] as const]

  const plan = (task: NewTask, photos: File[], shows: PhotoLinks) =>
    run(async () => {
      const { id, done_on } = await calls.createTask(task)
      await sendPhotos(photos, done_on ?? today(), { ...shows, task_id: id })
      setPlanning(false)
      toast('Dodano do kalendarza.')
    })
  return (
    <div className="details">
      <h2>{species?.emoji} {species?.name}</h2>
      {species && <p className="kind">{PLANT_KINDS[species.kind].label}</p>}
      {section && <p>W strefie <button className="quiet" onClick={() => onSection(section.id)}>{sectionName(section)}</button></p>}
      {species?.notes && <p className="care">{species.notes}</p>}
      <Field label="Gatunek">
        <select value={plant.species_id} onChange={(e) => onUpdate({ species_id: e.target.value })}>
          {garden.species.filter((s) => !s.archived_at || s.id === plant.species_id).map((s) => <option key={s.id} value={s.id}>{s.emoji} {s.name}</option>)}
        </select>
      </Field>
      <div className="row">
        <Field label="Rozmiar">
          <select value={plant.spread} onChange={(e) => onUpdate({ spread: Number(e.target.value) })}>
            {spreads.map(([m, label]) => <option key={m} value={m}>{label}</option>)}
          </select>
        </Field>
        <Field label="Posadzone">
          <input type="date" value={plant.planted_on ?? ''} onChange={(e) => onUpdate({ planted_on: e.target.value || null })} />
        </Field>
      </div>
      <Field label="Liczba roślin w tej grupie (opcjonalnie)">
        <input
          type="number"
          min={1}
          max={10000}
          value={count}
          onChange={(e) => setCount(e.target.value)}
          onBlur={(e) => {
            const next = count === '' ? null : Number(count)
            if (e.target.reportValidity() && next !== plant.plant_count) onUpdate({ plant_count: next })
          }}
        />
      </Field>
      <Field label="Notatki">
        <textarea
          rows={3}
          maxLength={4000}
          value={notes}
          onChange={(e) => setNotes(e.target.value)}
          onBlur={() => notes.trim() !== (plant.notes ?? '') && onUpdate({ notes: notes.trim() || null })}
        />
      </Field>
      <div className="buttons">
        <button className="primary" onClick={() => setPlanning(true)}>Zaplanuj pracę</button>
        <Link className="button" to={`zdjecia?roslina=${plant.id}`}>Galeria</Link>
        <Link className="button" to={`zdrowie?nowe=${plant.id}`}>Dodaj szkodnika lub chorobę</Link>
        <Link className="button" to={`zdrowie?roslina=${plant.id}`}>Historia zdrowia</Link>
        <button onClick={onArchive}>Przenieś do archiwum</button>
        <ConfirmButton confirm="Usunąć? Przez 30 dni można przywrócić z kosza w aplikacji na telefon." onConfirm={onRemove}>Usuń z planu</ConfirmButton>
      </div>
      <p className="hint">Archiwum zachowuje zdjęcia i całą historię, a roślinę można z niego przywrócić.</p>
      {planning && (
        <Dialog title="Zaplanuj pracę" onClose={() => setPlanning(false)}>
          <TaskForm garden={garden} initial={{ plant_id: plant.id }} busy={busy} onSubmit={plan} />
        </Dialog>
      )}
    </div>
  )
}

/** A plant's details for someone who can't change them. */
function PlantFacts({ plant, species }: { plant: Plant; species: Species | undefined }) {
  return (
    <div className="details">
      <h2>{species?.emoji} {species?.name}</h2>
      {species && <p className="kind">{PLANT_KINDS[species.kind].label}</p>}
      <p>{plant.planted_on ? `Posadzone ${fullDay(plant.planted_on)}` : 'Data posadzenia nieznana'}</p>
    </div>
  )
}

/** What grows in the area, most numerous first. */
function Inventory({ plants, highlighted, onPick }: {
  plants: Plant[]
  highlighted: string | null
  onPick: (species: string) => void
}) {
  const { garden } = useGarden()
  const counts = new Map<string, number>()
  for (const p of plants) counts.set(p.species_id, (counts.get(p.species_id) ?? 0) + 1)
  const listed = garden.species.filter((s) => counts.has(s.id)).sort((a, b) => counts.get(b.id)! - counts.get(a.id)!)
  if (listed.length === 0) return <p className="hint">Tu jeszcze nic nie rośnie.</p>
  return (
    <>
      <h2>{markCount(plants.length)}</h2>
      <div className="species" role="group" aria-label="Pokaż na planie">
        {listed.map((s) => (
          <button key={s.id} aria-pressed={s.id === highlighted} onClick={() => onPick(s.id)}>
            <span>{s.emoji}</span> {s.name} <small>{counts.get(s.id)}</small>
          </button>
        ))}
      </div>
    </>
  )
}
