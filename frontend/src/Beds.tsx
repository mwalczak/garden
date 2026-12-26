import { type FormEvent, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import type { Bed, Crop, GardenEvent, NewCrop, Rect, Stage, Task, TaskKind } from './api'
import { BED_ICON, repeated, STAGES, stateOf } from './crops'
import { dayAndMonth, fullDay, today } from './dates'
import { EVENT_ICON } from './Events'
import { useGarden } from './garden'
import { kindOf, speciesName } from './health'
import { keys, TASK_KINDS } from './labels'
import { ConfirmButton, Dialog, Field, useAction } from './ui'

const metres = (n: number) => n.toLocaleString('pl', { maximumFractionDigits: 2 })
export const sizeOf = ({ width, height }: Rect) => `${metres(width)} × ${metres(height)} m`

/** Names a bed and says where it is, or changes one that has an `id`. */
export function BedDialog({ bed, unmarked = [], onClose, onSaved }: {
  bed: Partial<Bed> & { area_id: string }
  /** Those the place just drawn may be of, instead of a new one. */
  unmarked?: Bed[]
  onClose: () => void
  onSaved: (bed: Bed) => void
}) {
  const { garden, calls } = useGarden()
  const { busy, run } = useAction()
  const [id] = useState(() => bed.id ?? crypto.randomUUID())
  const [known, setKnown] = useState<string | undefined>(bed.id)
  const [name, setName] = useState(bed.name ?? '')
  const [area_id, setArea] = useState(bed.area_id)
  const [place, setPlace] = useState(bed.place ?? null)
  const area = garden.areas.find((a) => a.id === area_id)!
  const number = (key: keyof Rect, label: string, max: number) => (
    <Field label={label}>
      <input type="number" required min={key === 'x' || key === 'y' ? 0 : 0.2} max={max} step="any" defaultValue={place![key]} onChange={(e) => setPlace((p) => ({ ...p!, [key]: e.target.valueAsNumber }))} />
    </Field>
  )
  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => onSaved(await (known ? calls.updateBed(known, { name, area_id, place }) : calls.createBed({ id, name, area_id, place }))))
  }
  return (
    <Dialog title={bed.id ? 'Zmień miejsce' : 'Nowe miejsce na uprawy'} onClose={onClose}>
      <form onSubmit={submit}>
        {unmarked.length > 0 && (
          <Field label="Które to miejsce">
            <select value={known ?? ''} onChange={(e) => { setKnown(e.target.value || undefined); setName(unmarked.find((b) => b.id === e.target.value)?.name ?? '') }}>
              <option value="">Nowe</option>
              {unmarked.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </Field>
        )}
        <Field label="Nazwa skrzyni lub grządki"><input required maxLength={100} value={name} placeholder="np. Skrzynia przy tarasie" onChange={(e) => setName(e.target.value)} /></Field>
        <Field label="Część ogrodu">
          <select value={area_id} onChange={(e) => { setArea(e.target.value); setPlace(null) }}>
            {garden.areas.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
          </select>
        </Field>
        {place ? (
          <>
            <div className="row">{number('x', 'Od lewej, m', area.width)}{number('y', 'Od góry, m', area.height)}</div>
            <div className="row">{number('width', 'Szerokość, m', area.width)}{number('height', 'Długość, m', area.height)}</div>
          </>
        ) : (
          <p className="hint">Miejsce zaznaczysz na planie, narzędziem „Grządki”. Historię upraw można prowadzić także bez tego.</p>
        )}
        <button className="primary" disabled={busy}>Zapisz</button>
      </form>
    </Dialog>
  )
}

/** E.g. "10 marca – 5 maja 2026", or what is known of it. */
export function daysOf({ grown_from: from, grown_to: to }: Pick<Crop, 'grown_from' | 'grown_to'>): string | null {
  if (from && to) return `${from.slice(0, 4) === to.slice(0, 4) ? dayAndMonth(from) : fullDay(from)} – ${fullDay(to)}`
  return from ? `od ${fullDay(from)}` : to ? `do ${fullDay(to)}` : null
}

/** The crops of a year in one line, e.g. "🥬 Szpinak (przedplon), 🍅 Pomidor". */
export function CropLine({ crops }: { crops: Crop[] }) {
  const { garden } = useGarden()
  return crops.map((c) => speciesName(garden, c.species_id) + (c.stage === 'main' ? '' : ` (${STAGES[c.stage].toLocaleLowerCase('pl')})`)).join(', ')
}

export interface Entries { tasks: Task[]; events: GardenEvent[] }
const taskText = (t: Task) => `${kindOf(t).icon} ${kindOf(t).label}, ${fullDay(t.done_on ?? t.due_on)}${t.notes ? `: ${t.notes.slice(0, 60)}` : ''}`
const eventText = (e: GardenEvent) => `${EVENT_ICON} ${e.name}, ${fullDay(e.day)}`

/** The entries of the calendar a crop is linked with. */
export function linked({ tasks, events }: Entries, crop: Pick<NewCrop, 'task_ids' | 'event_ids'>) {
  return [
    ...tasks.filter((t) => crop.task_ids.includes(t.id)).map((t) => ({ id: t.id, text: taskText(t), day: t.due_on })),
    ...events.filter((e) => crop.event_ids.includes(e.id)).map((e) => ({ id: e.id, text: eventText(e), day: e.day })),
  ]
}

/** Writes down or plans a crop, or changes a `stored` one, next to what grew in the bed before. */
export function CropDialog({ bed, crop, stored, entries, onClose, onChanged }: {
  bed: Bed
  crop: Partial<Crop>
  stored: boolean
  entries: Entries
  onClose: () => void
  onChanged: () => Promise<unknown>
}) {
  const { garden, calls } = useGarden()
  const { busy, run } = useAction()
  const now = today()
  const [id] = useState(() => crop.id ?? crypto.randomUUID())
  const species = garden.species.filter((s) => !s.archived_at || s.id === crop.species_id)
  const [body, setBody] = useState<NewCrop>(() => ({
    species_id: crop.species_id ?? '', year: crop.year ?? Number(now.slice(0, 4)), stage: crop.stage ?? 'main', grown_from: crop.grown_from ?? null,
    grown_to: crop.grown_to ?? null, notes: crop.notes ?? null, task_ids: crop.task_ids ?? [], event_ids: crop.event_ids ?? [],
  }))
  const [work, setWork] = useState<TaskKind | ''>('')
  // What is saved already isn't made again when a later step failed.
  const kept = useRef(stored)
  const made = useRef<string | null>(null)
  const set = (change: Partial<NewCrop>) => setBody((b) => ({ ...b, ...change }))
  const before = [...new Set(bed.crops.filter((c) => c.id !== id && c.year < body.year).map((c) => c.year))].slice(0, 4)
  const beside = bed.crops.filter((c) => c.id !== id && c.year === body.year)
  const again = body.species_id ? repeated(bed, { ...body, id }, garden.crop_rest_years) : []
  const near = (day: string) => Math.abs(Date.parse(day) - Date.parse(body.grown_from ?? `${body.year}-06-15`))
  const offered = [
    ...entries.tasks.filter((t) => !body.task_ids.includes(t.id)).map((t) => ({ value: `task:${t.id}`, text: taskText(t), day: t.done_on ?? t.due_on })),
    ...entries.events.filter((e) => !body.event_ids.includes(e.id)).map((e) => ({ value: `event:${e.id}`, text: eventText(e), day: e.day })),
  ].sort((a, b) => near(a.day) - near(b.day)).slice(0, 100)
  const add = (value: string) => {
    const [type, entry = ''] = value.split(':')
    set(type === 'task' ? { task_ids: [...body.task_ids, entry] } : { event_ids: [...body.event_ids, entry] })
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      await (kept.current ? calls.updateCrop(id, body) : calls.createCrop(bed.id, { id, ...body }))
      kept.current = true
      if (work && body.grown_from) {
        made.current ??= (await calls.createTask({
          kind: work, notes: bed.name, area_id: null, species_id: body.species_id, plant_id: null, due_on: body.grown_from,
          done_on: body.grown_from <= now ? body.grown_from : null, repeat_days: null,
        })).id
        await calls.updateCrop(id, { task_ids: [...body.task_ids, made.current] })
      }
      await onChanged()
      onClose()
    })
  }
  return (
    <Dialog title={`${BED_ICON} ${bed.name}`} onClose={onClose}>
      <form onSubmit={submit}>
        <div className="row">
          <Field label="Co rośnie">
            <select required value={body.species_id} onChange={(e) => set({ species_id: e.target.value })}>
              <option value="">Wybierz roślinę</option>
              {species.map((s) => <option key={s.id} value={s.id}>{s.emoji} {s.name}</option>)}
            </select>
          </Field>
          <Field label="Sezon"><input type="number" required min={1900} max={2200} value={body.year || ''} onChange={(e) => set({ year: e.target.valueAsNumber || 0 })} /></Field>
        </div>
        {again.length > 0 && <p className="warning">{speciesName(garden, body.species_id)}: ta sama uprawa była tu w {again.join(', ')}.</p>}
        <div className="before">
          <strong>Co rosło tu wcześniej</strong>
          {before.length === 0 && <p className="hint">Nie zapisano wcześniejszych upraw.</p>}
          {before.map((year) => <p key={year}>{year}: <CropLine crops={bed.crops.filter((c) => c.year === year && c.id !== id)} /></p>)}
          {beside.length > 0 && <p>W tym samym sezonie: <CropLine crops={beside} /></p>}
        </div>
        <div className="buttons" role="group" aria-label="Kolejność w sezonie">
          {keys(STAGES).map((s: Stage) => <button key={s} type="button" aria-pressed={body.stage === s} onClick={() => set({ stage: s })}>{STAGES[s]}</button>)}
        </div>
        <div className="row">
          <Field label="Od (opcjonalnie)"><input type="date" value={body.grown_from ?? ''} onChange={(e) => set({ grown_from: e.target.value || null })} /></Field>
          <Field label="Do (opcjonalnie)"><input type="date" min={body.grown_from ?? undefined} value={body.grown_to ?? ''} onChange={(e) => set({ grown_to: e.target.value || null })} /></Field>
        </div>
        <Field label="Notatka"><textarea rows={2} maxLength={4000} value={body.notes ?? ''} onChange={(e) => set({ notes: e.target.value || null })} /></Field>
        {linked(entries, body).map((e) => (
          <p key={e.id} className="linked">
            <Link to={`../kalendarz?dzien=${e.day}`} relative="path">{e.text}</Link>
            <button type="button" className="quiet" onClick={() => set({ task_ids: body.task_ids.filter((t) => t !== e.id), event_ids: body.event_ids.filter((t) => t !== e.id) })}>Odłącz</button>
          </p>
        ))}
        {offered.length > 0 && (
          <Field label="Połącz z wpisem z kalendarza">
            <select value="" onChange={(e) => add(e.target.value)}>
              <option value="">Wybierz pracę albo wydarzenie</option>
              {offered.map((o) => <option key={o.value} value={o.value}>{o.text}</option>)}
            </select>
          </Field>
        )}
        {body.grown_from && (
          <Field label={`Wpisz do kalendarza na ${dayAndMonth(body.grown_from)}`}>
            <select value={work} onChange={(e) => setWork(e.target.value as TaskKind | '')}>
              <option value="">Nic</option>
              {(['sowing', 'planting'] as const).map((k) => <option key={k} value={k}>{TASK_KINDS[k].icon} {TASK_KINDS[k].label}</option>)}
            </select>
          </Field>
        )}
        <button className="primary" disabled={busy}>Zapisz</button>
      </form>
      {stored && (
        <div className="dialog-foot">
          <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => run(async () => { await calls.deleteCrop(id); await onChanged(); onClose() })}>Usuń z historii</ConfirmButton>
        </div>
      )}
    </Dialog>
  )
}

/** What is known of a bed, beside the plan. */
export function BedDetails({ bed, onChange, onRemove }: { bed: Bed; onChange: () => void; onRemove: () => Promise<unknown> }) {
  const { garden } = useGarden()
  const now = today()
  const growing = bed.crops.filter((c) => stateOf(c, now) === 'growing')
  return (
    <div className="details">
      <h2>{BED_ICON} {bed.name}</h2>
      {bed.place && <p className="kind">{sizeOf(bed.place)}</p>}
      <p>{growing.length > 0 ? <>W tym sezonie: {growing.map((c) => speciesName(garden, c.species_id)).join(', ')}</> : 'W tym sezonie nic nie zapisano.'}</p>
      <div className="buttons">
        <Link className="button primary" to={`sezony?widok=uprawy&miejsce=${bed.id}`}>Historia upraw</Link>
        <button onClick={onChange}>Zmień nazwę lub wymiary</button>
        <RemoveBed bed={bed} onRemove={onRemove} />
      </div>
    </div>
  )
}

export function RemoveBed({ bed, onRemove }: { bed: Bed; onRemove: () => Promise<unknown> }) {
  return <ConfirmButton confirm={bed.crops.length > 0 ? 'Usunąć razem z historią upraw?' : 'Na pewno usunąć?'} onConfirm={() => void onRemove()}>Usuń miejsce</ConfirmButton>
}

/** Which crop an entry of the calendar is linked with, and a way to its bed. */
export function CropOf({ beds, id }: { beds: Bed[]; id: string }) {
  const { garden } = useGarden()
  return beds.flatMap((bed) => bed.crops.filter((c) => c.task_ids.includes(id) || c.event_ids.includes(id)).map((c) => (
    <small key={c.id}><Link to={`../sezony?widok=uprawy&miejsce=${bed.id}`} relative="path">{BED_ICON} {bed.name}: {speciesName(garden, c.species_id)}, {c.year}</Link></small>
  )))
}

/** The beds; empty until they are loaded, and for those who only look at the garden. */
export function useBeds() {
  const { calls, readOnly } = useGarden()
  const [beds, setBeds] = useState<Bed[]>([])
  useEffect(() => {
    if (!readOnly) calls.beds().then(setBeds, () => {})
  }, [calls, readOnly])
  return [beds, setBeds] as const
}
