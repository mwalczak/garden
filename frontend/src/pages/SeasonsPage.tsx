import { type ReactNode, useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { GardenEvent, SeasonNote } from '../api'
import { dayAndMonth, fullDay, today } from '../dates'
import { EVENT_ICON, EventDialog, newEvent } from '../Events'
import { useGarden } from '../garden'
import { plantOrSpecies } from '../health'
import { count } from '../labels'
import { NoteForm, NoteRow, useSeasonNotes } from '../SeasonNotes'
import { signs } from '../seasons'
import { Failed, Field, Loading } from '../ui'
import { Rotation } from './Rotation'

/** What is learnt from one season for the next: when nature started, what to do otherwise, and what grew where. */
export function SeasonsPage() {
  const [params, setParams] = useSearchParams()
  const view = params.get('widok') ?? 'oznaki'
  return (
    <main className="page">
      <h2>Sezony</h2>
      <div className="buttons" role="group" aria-label="Co pokazać">
        <button aria-pressed={view === 'oznaki'} onClick={() => setParams({})}>Pierwsze oznaki</button>
        <button aria-pressed={view === 'wnioski'} onClick={() => setParams({ widok: 'wnioski' })}>Wnioski na przyszły sezon</button>
        <button aria-pressed={view === 'uprawy'} onClick={() => setParams({ widok: 'uprawy' })}>Płodozmian</button>
      </div>
      {view === 'uprawy' ? <Rotation /> : view === 'wnioski' ? <Conclusions /> : <Signs />}
    </main>
  )
}

const compared = (shift: number, year: string) =>
  shift === 0 ? `tego samego dnia co w ${year}` : `${count(Math.abs(shift), 'dzień', 'dni', 'dni')} ${shift < 0 ? 'wcześniej' : 'później'} niż w ${year}`

function Signs() {
  const { garden, calls } = useGarden()
  const [events, setEvents] = useState<GardenEvent[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [open, setOpen] = useState<{ event: GardenEvent; stored: boolean } | null>(null)
  const load = useCallback(() => calls.events().then((all) => { setEvents(all); setError(null) }, (e: Error) => setError(e.message)), [calls])
  useEffect(() => void load(), [load])
  if (error && !events) return <Failed message={error} retry={load} />
  if (!events) return <Loading />
  const found = signs(events)
  const others = events.filter((e) => !e.first_sign).reverse()
  return (
    <>
      <p className="hint">Zapisuj, kiedy coś zdarzyło się po raz pierwszy w roku: zakwitł krokus, przyleciała pszczoła, dojrzał pomidor, przyszedł przymrozek. Wpisy o tej samej nazwie porównają się między latami.</p>
      <div className="buttons">
        <button className="primary" onClick={() => setOpen({ event: newEvent(today(), true), stored: false })}>Dodaj pierwszą oznakę</button>
      </div>
      {others.length > 0 && (
        <Field label="Oznacz wydarzenie, które już jest w kalendarzu">
          <select value="" onChange={(e) => setOpen({ event: { ...others.find((o) => o.id === e.target.value)!, first_sign: true }, stored: true })}>
            <option value="">Wybierz wydarzenie</option>
            {others.map((e) => <option key={e.id} value={e.id}>{fullDay(e.day)}: {e.name}</option>)}
          </select>
        </Field>
      )}
      {found.map(({ name, years }) => (
        <section key={name}>
          <h3>{name}</h3>
          <ul className="entries">
            {years.map(({ year, event, shift }, i) => (
              <li key={event.id} className="entry">
                <strong>{year}</strong>
                <span>
                  {dayAndMonth(event.day)}
                  {shift !== null && <small>{compared(shift, years[i + 1]!.year)}</small>}
                  {event.species_id && <small>{plantOrSpecies(garden, event)}</small>}
                  {event.notes && <small className="note">{event.notes}</small>}
                </span>
                <Link to={`../kalendarz?dzien=${event.day}`} relative="path">W kalendarzu</Link>
                <button className="quiet" onClick={() => setOpen({ event, stored: true })}>Zmień</button>
              </li>
            ))}
          </ul>
        </section>
      ))}
      {open && <EventDialog {...open} onClose={() => setOpen(null)} onChanged={load} />}
    </>
  )
}

function Conclusions() {
  const { garden, calls } = useGarden()
  const { notes, error, busy, act, load } = useSeasonNotes()
  const [events, setEvents] = useState<GardenEvent[]>([])
  const [adding, setAdding] = useState(false)
  // Without them only the names of the events are missing.
  useEffect(() => void calls.events().then(setEvents, () => {}), [calls])
  if (error && !notes) return <Failed message={error} retry={load} />
  if (!notes) return <Loading />
  const source = (note: SeasonNote): ReactNode => {
    const event = events.find((e) => e.id === note.event_id)
    if (event) return <Link to={`../kalendarz?dzien=${event.day}`} relative="path">{EVENT_ICON} {event.name}, {fullDay(event.day)}</Link>
    if (note.plant_id) return <Link to={`../rosliny?roslina=${note.plant_id}`} relative="path">{plantOrSpecies(garden, note)}</Link>
    if (note.species_id) return <Link to={`../zdjecia?gatunek=${note.species_id}`} relative="path">{plantOrSpecies(garden, note)}</Link>
    return note.event_id ? 'Wydarzenie' : 'Cały ogród'
  }
  return (
    <>
      <p className="hint">Uwagi, do których warto zajrzeć, planując kolejny sezon. Dodasz je tutaj, przy roślinie albo w wydarzeniu kalendarza. Nie mają terminu, więc nigdy nie są zaległe.</p>
      {adding ? (
        <NoteForm subject busy={busy} onSubmit={async (body) => (await act(() => calls.createSeasonNote(body))) && setAdding(false)} />
      ) : (
        <div className="buttons"><button className="primary" onClick={() => setAdding(true)}>Dodaj wniosek</button></div>
      )}
      {[...new Set(notes.map((n) => n.year))].map((year) => (
        <section key={year}>
          <h3>Z sezonu {year}</h3>
          <ul className="entries">
            {notes.filter((n) => n.year === year).map((n) => <NoteRow key={n.id} note={n} busy={busy} act={act}><small>{source(n)}</small></NoteRow>)}
          </ul>
        </section>
      ))}
    </>
  )
}
