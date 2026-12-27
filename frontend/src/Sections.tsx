import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'
import type { Photo, Plant, Section, Species } from './api'
import { useGarden } from './garden'
import { speciesName } from './health'
import { markCount } from './labels'
import { Photos } from './Photos'
import { cellsOn, knownPlants, plantsIn, sectionColor, sectionName, sectionsOf } from './sections'
import { ConfirmButton, Dialog, Field, useAction } from './ui'

/** Photos shown next to the plan; the gallery has the rest. */
const PHOTOS_SHOWN = 6

const byNumber = (sections: Section[]) => [...sections].sort((a, b) => a.number - b.number)

/** Adds a section, or renames and renumbers one. */
export function SectionDialog({ section, onClose, onSaved }: { section?: Section; onClose: () => void; onSaved: (id: string) => void }) {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const [id] = useState(() => section?.id ?? crypto.randomUUID())
  const [name, setName] = useState(section?.name ?? '')
  const [number, setNumber] = useState(() => {
    let free = 1
    while (garden.sections.some((s) => s.number === free)) free++
    return section?.number ?? free
  })
  const taken = garden.sections.some((s) => s.number === number && s.id !== section?.id)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      const body = { number, name: name.trim() || null }
      const saved = await (section ? calls.updateSection(id, body) : calls.createSection({ id, ...body }))
      change((g) => ({ ...g, sections: byNumber([...g.sections.filter((s) => s.id !== id), saved]) }))
      onSaved(id)
    })
  }
  return (
    <Dialog title={section ? 'Zmień strefę' : 'Nowa strefa'} onClose={onClose}>
      <form onSubmit={submit}>
        <div className="row">
          <Field label="Numer"><input type="number" required min={1} max={999} value={number || ''} onChange={(e) => setNumber(e.target.valueAsNumber || 0)} /></Field>
          <Field label="Nazwa (opcjonalnie)"><input maxLength={100} value={name} placeholder="np. Warzywnik" onChange={(e) => setName(e.target.value)} /></Field>
        </div>
        {taken && <p className="warning">Strefa z tym numerem już jest.</p>}
        <button className="primary" disabled={busy || taken}>Zapisz</button>
      </form>
    </Dialog>
  )
}

/** Chooses the section to mark on the plan, or the eraser (null). */
export function SectionPalette({ section, onPick }: { section: string | null; onPick: (id: string | null) => void }) {
  const { garden } = useGarden()
  const [adding, setAdding] = useState(false)
  return (
    <>
      <h2>Strefy</h2>
      {garden.sections.length === 0 ? <p className="hint">Dodaj pierwszą strefę, np. „Warzywnik”, a potem zaznacz jej pola na planie.</p> : (
        <div className="zones sections" role="group" aria-label="Strefa">
          {garden.sections.map((s) => (
            <button key={s.id} aria-pressed={s.id === section} onClick={() => onPick(s.id)}><i style={{ background: sectionColor(s) }} /> {sectionName(s)}</button>
          ))}
          <button aria-pressed={section === null} onClick={() => onPick(null)}><i className="none" /> Gumka</button>
        </div>
      )}
      <button onClick={() => setAdding(true)}>Nowa strefa</button>
      {adding && <SectionDialog onClose={() => setAdding(false)} onSaved={(id) => { setAdding(false); onPick(id) }} />}
    </>
  )
}

/** What grows in a section and its photos. */
export function SectionDetails({ section, onMark, onPick }: { section: Section; onMark: () => void; onPick: (plant: Plant) => void }) {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const [renaming, setRenaming] = useState(false)
  const [photos, setPhotos] = useState<Photo[]>([])
  const load = useCallback(async () => setPhotos((await calls.photosOfSection(section.id)).reverse()), [calls, section.id])
  useEffect(() => {
    setPhotos([])
    load().catch(() => {})
  }, [load])
  const plants = plantsIn(garden, section)
  const unplaced = garden.species.filter((s) => !s.archived_at && s.section_ids.includes(section.id) && !plants.some((p) => p.species_id === s.id))
  const plantsOf = (id: string) => knownPlants(garden.species.find((s) => s.id === id), section.id) ?? 'nie podano'
  return (
    <div className="details">
      <h2>{sectionName(section)}</h2>
      {plants.length === 0 && unplaced.length === 0 ? <p className="hint">W tej strefie jeszcze nic nie rośnie.</p> : (
        <>
          {plants.length > 0 && <p className="kind">{markCount(plants.length)}</p>}
          <div className="species" role="group" aria-label="Rośliny w strefie">
            {bySpecies(plants).map((same) => (
              <button key={same[0]!.id} onClick={() => onPick(same[0]!)}>{speciesName(garden, same[0]!.species_id)} <small>{markCount(same.length)}, roślin: {plantsOf(same[0]!.species_id)}</small></button>
            ))}
          </div>
          {unplaced.length > 0 && <p>Bez miejsca na planie: {unplaced.map((s) => `${s.emoji} ${s.name} (roślin: ${plantsOf(s.id)})`).join(', ')}</p>}
        </>
      )}
      {photos.length === 0 && <p className="hint">Nie ma jeszcze zdjęć tej strefy.</p>}
      <Photos photos={photos.slice(0, PHOTOS_SHOWN)} busy={busy} act={(action) => run(async () => { await action(); await load() })} />
      <div className="buttons">
        <Link className="button" to={`zdjecia?strefa=${section.id}`}>{photos.length > PHOTOS_SHOWN ? `Wszystkie zdjęcia (${photos.length})` : 'Galeria strefy'}</Link>
        <button onClick={() => setRenaming(true)}>Zmień nazwę lub numer</button>
        <button onClick={onMark}>Zmień granice</button>
        <ConfirmButton confirm="Usunąć strefę? Rośliny i zdjęcia zostaną." disabled={busy} onConfirm={() => run(async () => {
          await calls.deleteSection(section.id)
          change((g) => ({
            ...g,
            sections: g.sections.filter((s) => s.id !== section.id),
            species: g.species.map((s) => ({ ...s, section_ids: s.section_ids.filter((id) => id !== section.id), plant_counts: s.plant_counts.filter((c) => c.section_id !== section.id) })),
          }))
        })}>Usuń strefę</ConfirmButton>
      </div>
      {renaming && <SectionDialog section={section} onClose={() => setRenaming(false)} onSaved={() => setRenaming(false)} />}
    </div>
  )
}

/** Puts a species in sections without a place on the plan, and says how many plants of it grow there. */
export function SpeciesSectionsDialog({ species, onClose }: { species: Species; onClose: () => void }) {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const [chosen, setChosen] = useState(species.section_ids)
  const [counts, setCounts] = useState(() => new Map(species.plant_counts.map((c) => [c.section_id, String(c.count)])))
  // Where its plants stand it grows anyway.
  const standing = sectionsOf(garden, { ...species, section_ids: [] })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      // Those changed; out of a section, the number goes with it.
      const plant_counts = garden.sections.filter((s) => chosen.includes(s.id) || standing.includes(s))
        .map((s) => ({ section_id: s.id, count: Number(counts.get(s.id)) || null }))
        .filter((c) => c.count !== knownPlants(species, c.section_id))
      const saved = await calls.updateSpecies(species.id, { section_ids: chosen, plant_counts })
      change((g) => ({ ...g, species: g.species.map((s) => (s.id === saved.id ? saved : s)) }))
      onClose()
    })
  }
  return (
    <Dialog title={`${species.emoji} ${species.name}: strefy i liczba roślin`} onClose={onClose}>
      <form onSubmit={submit}>
        {garden.sections.map((s) => {
          const planted = standing.includes(s)
          const here = planted || chosen.includes(s.id)
          return (
            <div key={s.id} className="section-choice">
              <label className="check">
                <input type="checkbox" checked={here} disabled={planted} onChange={(e) => setChosen(e.target.checked ? [...chosen, s.id] : chosen.filter((id) => id !== s.id))} />
                {sectionName(s)} {planted && <small>rośnie tam na planie</small>}
              </label>
              {here && <input type="number" min={1} max={100000} aria-label={`Liczba roślin: ${sectionName(s)}`} placeholder="Nie podano" value={counts.get(s.id) ?? ''} onChange={(e) => setCounts(new Map(counts).set(s.id, e.target.value))} />}
            </div>
          )
        })}
        {garden.sections.length > 0 && <p className="hint">Obok strefy możesz wpisać, ile roślin tam rośnie. Znaczniki na planie nie zmieniają tej liczby.</p>}
        {garden.sections.length === 0 && <p className="hint">Najpierw dodaj strefę: na planie wybierz „Strefy”.</p>}
        <button className="primary" disabled={busy || garden.sections.length === 0}>Zapisz</button>
      </form>
    </Dialog>
  )
}

/** The plants of each species together, the most numerous first. */
function bySpecies(plants: Plant[]): Plant[][] {
  const groups = new Map<string, Plant[]>()
  for (const p of plants) groups.set(p.species_id, [...(groups.get(p.species_id) ?? []), p])
  return [...groups.values()].sort((a, b) => b.length - a.length)
}

/** The names of the sections whose numbers are on the plan above. */
export function SectionsLegend({ sections, areaId, selected, onPick }: { sections: Section[]; areaId: string; selected: string | null; onPick: (id: string) => void }) {
  const shown = sections.filter((s) => cellsOn(s, areaId).length > 0)
  if (shown.length === 0) return null
  return (
    <ul className="legend" aria-label="Strefy na planie">
      {shown.map((s) => (
        <li key={s.id}><button aria-pressed={s.id === selected} onClick={() => onPick(s.id)}><i style={{ background: sectionColor(s) }}>{s.number}</i> {s.name ?? sectionName(s)}</button></li>
      ))}
    </ul>
  )
}

/** Where a photo was taken; nothing to choose in a garden without sections. */
export function SectionField({ value, onChange }: { value: string | null; onChange: (id: string | null) => void }) {
  const { garden } = useGarden()
  if (garden.sections.length === 0) return null
  return (
    <Field label="Strefa">
      <select value={value ?? ''} onChange={(e) => onChange(e.target.value || null)}>
        <option value="">Cały ogród</option>
        {garden.sections.map((s) => <option key={s.id} value={s.id}>{sectionName(s)}</option>)}
      </select>
    </Field>
  )
}
