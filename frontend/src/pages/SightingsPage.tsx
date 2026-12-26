import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Sighting } from '../api'
import { today } from '../dates'
import { useGarden } from '../garden'
import { PhotoPicker, usePicture } from '../Photos'
import { lastOf, monthName, type Period, periodName, periodOf, SEASONS, toggleSeason, type When, whenOf } from '../sightings'
import { ConfirmButton, Dialog, Failed, Field, Loading, useAction } from '../ui'

const MONTHS = Array.from({ length: 12 }, (_, i) => i + 1)
const nameOf = (s: Sighting) => s.name ?? 'Nieznane zwierzę'

/** Animals seen in the garden: just a name, a photo and when. */
export function SightingsPage() {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const [sightings, setSightings] = useState<Sighting[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [editing, setEditing] = useState<Sighting | 'new' | null>(null)
  const load = useCallback(async () => {
    setSightings(await calls.sightings())
    setError(null)
  }, [calls])
  const reload = useCallback(() => load().catch((e: Error) => setError(e.message)), [load])
  useEffect(() => void reload(), [reload])

  if (error && !sightings) return <Failed message={error} retry={reload} />
  if (!sightings) return <Loading />
  const act = async (action: () => Promise<unknown>) => {
    const done = await run(action)
    // Also after a failure: a part of it may have been saved.
    await reload()
    if (done) setEditing(null)
  }
  return (
    <main className="page">
      <header className="section-head">
        <h2>Mieszkańcy i goście</h2>
        <button className="primary" onClick={() => setEditing('new')}>Dodaj zwierzę</button>
      </header>
      {sightings.length === 0 && <p className="hint">Zapisz, jakie zwierzęta widujesz w ogrodzie. Wystarczy nazwa albo samo zdjęcie.</p>}
      <ul className="sightings">
        {sightings.map((s) => (
          <li key={s.id}>
            <button onClick={() => setEditing(s)}>
              {s.photo_id ? <SightingPicture id={s.photo_id} size="small" /> : <span className="no-photo" aria-hidden="true">🐾</span>}
              <span>{nameOf(s)}<small>{periodName(s)}</small></span>
            </button>
          </li>
        ))}
      </ul>
      {editing === 'new' && (
        <Dialog title="Nowe zwierzę" onClose={() => setEditing(null)}>
          <SightingForm busy={busy} onSubmit={({ name, period, file }) => act(() => calls.createSighting({ name, ...period }, file))} />
        </Dialog>
      )}
      {editing && editing !== 'new' && (
        <Dialog title={nameOf(editing)} onClose={() => setEditing(null)}>
          <SightingForm
            initial={editing}
            busy={busy}
            onSubmit={({ name, period, file, removed }) => act(async () => {
              // In this order there is always a name or a photo.
              if (file) await calls.setSightingPhoto(editing.id, file)
              await calls.updateSighting(editing.id, { name, ...period })
              if (removed && !file) await calls.deleteSightingPhoto(editing.id)
            })}
          />
          <div className="dialog-foot">
            <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => void act(() => calls.deleteSighting(editing.id))}>Usuń wpis</ConfirmButton>
          </div>
        </Dialog>
      )}
    </main>
  )
}

function SightingPicture({ id, size }: { id: string; size: 'small' | 'full' }) {
  const url = usePicture(id, size)
  return <span className={`sighting-picture ${size}`}>{url && <img src={url} alt="" />}</span>
}

interface Entry {
  name: string | null
  /** Left out when it didn't change. */
  period: Period | undefined
  file: File | null
  /** The photo it had is to go. */
  removed: boolean
}

function SightingForm({ initial, busy, onSubmit }: { initial?: Sighting; busy: boolean; onSubmit: (entry: Entry) => void }) {
  const [first] = useState(() => whenOf(initial ?? { seen_from: today(), seen_to: today(), seasons: [] }))
  const [name, setName] = useState(initial?.name ?? '')
  const [when, setWhen] = useState<When>(first)
  const [files, setFiles] = useState<File[]>([])
  const [removed, setRemoved] = useState(false)
  const file = files.at(-1) ?? null
  const photo = removed || file ? null : initial?.photo_id
  const enough = (name.trim() !== '' || file !== null || Boolean(photo)) && (when.kind !== 'seasons' || when.seasons.length > 0)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ name: name.trim() || null, period: initial && when === first ? undefined : periodOf(when), file, removed })
  }
  const kind = (value: When['kind'], label: string) => (
    <button type="button" aria-pressed={when.kind === value} onClick={() => setWhen({ ...when, kind: value })}>{label}</button>
  )
  const monthField = (label: string, field: 'first' | 'last') => (
    <Field label={label}>
      <select value={when[field]} onChange={(e) => setWhen({ ...when, [field]: Number(e.target.value) })}>
        {MONTHS.map((m) => <option key={m} value={m}>{monthName(m)}</option>)}
      </select>
    </Field>
  )
  return (
    <form onSubmit={submit}>
      {photo && (
        <div>
          <SightingPicture id={photo} size="full" />
          <button type="button" className="quiet" onClick={() => setRemoved(true)}>Usuń zdjęcie</button>
        </div>
      )}
      <Field label="Jakie to zwierzę">
        <input maxLength={200} placeholder="Np. jeż. Nie wiesz? Wystarczy zdjęcie." value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
      <PhotoPicker label={photo ? 'Inne zdjęcie' : 'Zdjęcie'} single files={files} onChange={setFiles} />
      <fieldset className="choices">
        <legend>Kiedy</legend>
        <div className="buttons">
          {kind('day', 'Dzień')}
          {kind('period', 'Okres')}
          {kind('seasons', 'Pory roku')}
          {kind('unknown', 'Nie pamiętam')}
        </div>
      </fieldset>
      {when.kind === 'day' && (
        <Field label="Dzień">
          <input type="date" required max={today()} value={when.day} onChange={(e) => setWhen({ ...when, day: e.target.value })} />
        </Field>
      )}
      {when.kind === 'seasons' && (
        <>
          <div className="buttons">
            {([{ id: 'all', name: 'cały rok' }, ...SEASONS] as const).map(({ id, name }) => (
              <button
                key={id}
                type="button"
                aria-pressed={id === 'all' ? when.seasons.length === SEASONS.length : when.seasons.includes(id)}
                onClick={() => setWhen({ ...when, seasons: toggleSeason(when.seasons, id) })}
              >
                {name}
              </button>
            ))}
          </div>
          <p className="hint">Wybierz jedną lub kilka. Bez podawania roku.</p>
        </>
      )}
      {when.kind === 'period' && (
        <>
          <div className="buttons">
            {SEASONS.map((s) => (
              <button
                key={s.name}
                type="button"
                aria-pressed={when.first === s.first && when.last === lastOf(s.first)}
                onClick={() => setWhen({ ...when, first: s.first, last: lastOf(s.first) })}
              >
                {s.name}
              </button>
            ))}
          </div>
          <div className="row">
            {monthField('Od', 'first')}
            {monthField('Do', 'last')}
            <Field label="Rok">
              <input type="number" required min={1900} max={Number(today().slice(0, 4))} value={when.year || ''} onChange={(e) => setWhen({ ...when, year: Number(e.target.value) })} />
            </Field>
          </div>
          {when.year >= 1900 && <p className="hint">{periodName(periodOf(when))}</p>}
        </>
      )}
      <button className="primary" disabled={busy || !enough}>Zapisz</button>
    </form>
  )
}
