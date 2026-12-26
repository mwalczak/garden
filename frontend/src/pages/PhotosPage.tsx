import { type FormEvent, useCallback, useEffect, useLayoutEffect, useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import type { Photo, PhotoLinks } from '../api'
import { Compare } from '../Compare'
import { dayAndMonth, monthOf, monthTitle, today } from '../dates'
import { type EventChoice, EventFields, saveChoice } from '../Events'
import { useGarden } from '../garden'
import { findPlant, plantName, speciesName } from '../health'
import { count } from '../labels'
import { linksOf, PhotoPicker, Photos, SubjectField, subjectOf, useSendPhotos } from '../Photos'
import { SectionField } from '../Sections'
import { sectionName, suggestedSection } from '../sections'
import { Dialog, Failed, Field, Loading, useAction } from '../ui'

/** Symptoms are in the history of plants' health; here they would hide how a plant looks. */
const ofHealth = (p: Photo) => p.occurrence_id !== null || p.check_id !== null

/** How far each visit was scrolled when it was left for the calendar, to come back to the same place. */
const left = new Map<string, number>()

/** The garden's photos by year and month, or the gallery of a plant or species by year. */
export function PhotosPage() {
  const { calls, garden } = useGarden()
  const { busy, run } = useAction()
  const sendPhotos = useSendPhotos()
  const [params, setParams] = useSearchParams()
  const [photos, setPhotos] = useState<Photo[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [adding, setAdding] = useState(false)
  /** What photos are being chosen for; null when a photo just opens. */
  const [mode, setMode] = useState<'compare' | 'mark' | null>(null)
  const [chosen, setChosen] = useState<string[]>([])
  const [target, setTarget] = useState<string | null>(null)
  const load = useCallback(async () => {
    setPhotos(await calls.photos())
    setError(null)
  }, [calls])
  const reload = useCallback(() => load().catch((e: Error) => setError(e.message)), [load])
  useEffect(() => void reload(), [reload])
  const { key } = useLocation()
  const loaded = photos !== null
  useLayoutEffect(() => {
    if (loaded && left.has(key)) window.scrollTo(0, left.get(key)!)
  }, [loaded, key])

  if (error && !photos) return <Failed message={error} retry={reload} />
  if (!photos) return <Loading />
  const act = async (action: () => Promise<unknown>) => {
    const done = await run(action)
    // Also after a failure: a part of it may have been saved.
    await reload()
    return done
  }
  const plant = findPlant(garden, params.get('roslina'))
  const species = garden.species.find((s) => s.id === (plant?.species_id ?? params.get('gatunek')))
  const general = params.get('gatunek') === 'ogrod'
  // `brak`: photos of no section.
  const place = params.get('strefa')
  const section = garden.sections.find((s) => s.id === place)
  const about = photos
    .filter((p) => !place || (place === 'brak' ? p.section_id === null : p.section_id === place))
    .filter((p) => (plant ? p.plant_id === plant.id : species ? p.species_id === species.id : !general || p.species_id === null))
    .toReversed()
  const shown = species ? about.filter((p) => !ofHealth(p)) : about
  const symptoms = about.length - shown.length
  const add = async (files: File[], day: string, shows: PhotoLinks, event: EventChoice, notes: string | null) => {
    if (await act(async () => sendPhotos(files, day, { ...shows, ...await saveChoice(calls, event, shows, day, notes) }, notes))) setAdding(false)
  }
  const pick = (name: string, value: string) => {
    const next = new URLSearchParams(params)
    if (value) next.set(name, value)
    else next.delete(name)
    setParams(next)
    setChosen([])
  }
  const start = (next: typeof mode) => {
    setMode(next)
    setChosen([])
  }
  const mark = async () => {
    if (await act(() => calls.putPhotosInSection(chosen, target))) start(null)
  }
  const title = plant ? plantName(garden, plant.id) : species ? speciesName(garden, species.id) : section ? `Zdjęcia: ${sectionName(section)}` : 'Zdjęcia'
  // Two at most: once there are, they are shown, the older one first.
  const pair = mode === 'compare' && chosen.length === 2 ? photos.filter((p) => chosen.includes(p.id)) as [Photo, Photo] : null
  const choice = mode ? { chosen, onChoose: (id: string) => setChosen(chosen.includes(id) ? chosen.filter((c) => c !== id) : [...chosen, id]) } : undefined
  const pictured = new Set(photos.map((p) => p.species_id))
  return (
    <main className="page">
      <header className="section-head">
        <h2>{title}</h2>
        <div className="buttons">
          {shown.length > 1 && mode !== 'mark' && <button onClick={() => start(mode ? null : 'compare')}>{mode ? 'Anuluj porównanie' : 'Porównaj dwa zdjęcia'}</button>}
          {shown.length > 0 && garden.sections.length > 0 && !mode && <button onClick={() => { start('mark'); setTarget(garden.sections[0]!.id) }}>Przypisz do strefy</button>}
          <button className="primary" onClick={() => setAdding(true)}>Dodaj zdjęcia</button>
        </div>
      </header>
      {mode === 'mark' && (
        <div className="marking">
          <p role="status">{chosen.length === 0 ? 'Wybierz zdjęcia, które chcesz przypisać do strefy.' : `Wybrano ${count(chosen.length, 'zdjęcie', 'zdjęcia', 'zdjęć')}.`}</p>
          <SectionField value={target} onChange={setTarget} />
          <div className="buttons">
            <button className="primary" disabled={busy || chosen.length === 0} onClick={() => void mark()}>Przypisz</button>
            <button onClick={() => setChosen(chosen.length === shown.length ? [] : shown.map((p) => p.id))}>{chosen.length === shown.length ? 'Odznacz wszystkie' : `Zaznacz wszystkie (${shown.length})`}</button>
            <button onClick={() => start(null)}>Anuluj</button>
          </div>
        </div>
      )}
      {mode === 'compare' && <p className="hint" role="status">{chosen.length === 0 ? 'Wybierz dwa zdjęcia.' : 'Wybierz drugie zdjęcie.'}</p>}
      {species ? (
        <p className="links">
          {plant && <Link to={`?gatunek=${species.id}`}>Zdjęcia całego gatunku</Link>}
          {garden.plants.some((p) => p.species_id === species.id)
            ? <Link to={`..?gatunek=${species.id}`} relative="path">Na planie</Link>
            : <Link to={species.archived_at || plant ? '../rosliny?widok=archiwum' : '../rosliny'} relative="path">Na liście roślin</Link>}
          {symptoms > 0 && <Link to={`../zdrowie${plant ? `?roslina=${plant.id}` : ''}`} relative="path">Zdjęcia objawów ({symptoms})</Link>}
          <Link to="?">Wszystkie zdjęcia</Link>
        </p>
      ) : (
        <Field label="Pokaż">
          <select value={general ? 'ogrod' : ''} onChange={(e) => pick('gatunek', e.target.value)}>
            <option value="">Wszystkie zdjęcia</option>
            <option value="ogrod">Cały ogród, bez wskazanej rośliny</option>
            {garden.species.filter((s) => pictured.has(s.id)).map((s) => <option key={s.id} value={s.id}>{s.emoji} {s.name}</option>)}
          </select>
        </Field>
      )}
      {garden.sections.length > 0 && (
        <Field label="Strefa">
          <select value={place ?? ''} onChange={(e) => pick('strefa', e.target.value)}>
            <option value="">Wszystkie strefy</option>
            {garden.sections.map((s) => <option key={s.id} value={s.id}>{sectionName(s)}</option>)}
            <option value="brak">Bez wskazanej strefy</option>
          </select>
        </Field>
      )}
      {shown.length === 0 && <p className="hint">Nie ma tu jeszcze zdjęć.</p>}
      {groups(shown, (p) => p.taken_on.slice(0, 4)).map(([year, taken]) => (
        <section key={year}>
          <h3>{year} <small>{count(taken.length, 'zdjęcie', 'zdjęcia', 'zdjęć')}</small></h3>
          {species ? <Photos photos={taken} busy={busy} act={act} caption={(p) => dayAndMonth(p.taken_on)} choice={choice} /> : groups(taken, (p) => monthOf(p.taken_on)).map(([month, some]) => (
            <div key={month} className="month-photos">
              <h4><Link to={`../kalendarz?miesiac=${month}`} relative="path" title="Pokaż w kalendarzu" onClick={() => left.set(key, window.scrollY)}>{monthTitle(month).split(' ')[0]}</Link></h4>
              <Photos photos={some} busy={busy} act={act} choice={choice} />
            </div>
          ))}
        </section>
      ))}
      {pair && <Dialog title="Kiedyś i dziś" onClose={() => setChosen([])}><Compare photos={pair} /></Dialog>}
      {adding && (
        <Dialog title="Dodaj zdjęcia" onClose={() => setAdding(false)}>
          <AddPhotos subject={subjectOf(plant ? { plant_id: plant.id } : { species_id: species?.id })} section={section?.id ?? null} busy={busy} onSubmit={add} />
        </Dialog>
      )}
    </main>
  )
}

/** In the order given. */
function groups(photos: Photo[], by: (photo: Photo) => string): [string, Photo[]][] {
  const found = new Map<string, Photo[]>()
  for (const p of photos) found.set(by(p), [...(found.get(by(p)) ?? []), p])
  return [...found]
}

function AddPhotos({ subject: first, section: place, busy, onSubmit }: { subject: string; section: string | null; busy: boolean; onSubmit: (files: File[], day: string, shows: PhotoLinks, event: EventChoice, notes: string | null) => void }) {
  const [files, setFiles] = useState<File[]>([])
  const [day, setDay] = useState(today())
  const { garden } = useGarden()
  const [subject, setSubject] = useState(first)
  const [section, setSection] = useState(() => place ?? suggestedSection(garden, null, null, linksOf(first).plant_id))
  const [notes, setNotes] = useState('')
  const [event, setEvent] = useState<EventChoice>(null)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit(files, day, { ...linksOf(subject), section_id: section }, event, notes.trim() || null)
  }
  return (
    <form onSubmit={submit}>
      <PhotoPicker label="Zdjęcia" files={files} onChange={setFiles} />
      <SubjectField label="Przypisz do rośliny" value={subject} onChange={(next) => {
        setSection(suggestedSection(garden, section, linksOf(subject).plant_id, linksOf(next).plant_id))
        setSubject(next)
      }} />
      <SectionField value={section} onChange={setSection} />
      <div className="row">
        <Field label="Data wykonania zdjęć"><input type="date" required max={today()} value={day} onChange={(e) => setDay(e.target.value)} /></Field>
        <Field label="Opis zdjęć"><input maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} /></Field>
      </div>
      <EventFields value={event} day={day} onChange={setEvent} />
      <button className="primary" disabled={busy || files.length === 0}>Zapisz</button>
    </form>
  )
}
