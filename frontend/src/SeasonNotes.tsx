import { type FormEvent, type ReactNode, useCallback, useEffect, useState } from 'react'
import type { SeasonNote } from './api'
import { today } from './dates'
import { useGarden } from './garden'
import { linksOf, SubjectField } from './Photos'
import { ConfirmButton, Field, Loading, useAction } from './ui'

export const NOTE_ICON = '💡'

/** All conclusions for next seasons, latest year first; `act` changes them and loads them again. */
export function useSeasonNotes() {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const [notes, setNotes] = useState<SeasonNote[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(
    () => calls.seasonNotes().then((all) => { setNotes(all); setError(null) }, (e: Error) => setError(e.message)),
    [calls],
  )
  useEffect(() => void load(), [load])
  const act = (action: () => Promise<unknown>) => run(async () => { await action(); await load() })
  return { notes, error, busy, act, load }
}
type Changing = Pick<ReturnType<typeof useSeasonNotes>, 'busy' | 'act'>

/** One conclusion, which can be changed in place; `children` say what it is about. */
export function NoteRow({ note, busy, act, children }: Changing & { note: SeasonNote; children?: ReactNode }) {
  const { calls } = useGarden()
  const [editing, setEditing] = useState(false)
  return (
    <li className="entry">
      <span className="entry-icon">{NOTE_ICON}</span>
      {editing ? (
        <div>
          <NoteForm note={note} busy={busy} onSubmit={async ({ year, text }) => (await act(() => calls.updateSeasonNote(note.id, { year, text }))) && setEditing(false)} />
          <div className="buttons">
            <button type="button" onClick={() => setEditing(false)}>Anuluj</button>
            <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => act(() => calls.deleteSeasonNote(note.id))}>Usuń</ConfirmButton>
          </div>
        </div>
      ) : (
        <>
          <span><span className="care">{note.text}</span>{children}</span>
          <button type="button" className="quiet" onClick={() => setEditing(true)}>Zmień</button>
        </>
      )}
    </li>
  )
}

/** With `subject` it is chosen here what the conclusion is about. */
export function NoteForm({ note, subject = false, busy, onSubmit }: {
  note?: SeasonNote
  subject?: boolean
  busy: boolean
  onSubmit: (body: { year: number; text: string; plant_id?: string | null; species_id?: string | null }) => void
}) {
  const [text, setText] = useState(note?.text ?? '')
  const [year, setYear] = useState(String(note?.year ?? today().slice(0, 4)))
  const [about, setAbout] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ year: Number(year), text, ...(subject && linksOf(about)) })
  }
  return (
    <form onSubmit={submit}>
      <Field label="Wniosek"><textarea required rows={2} maxLength={4000} value={text} placeholder="np. Posadzić pomidory w większych odstępach" onChange={(e) => setText(e.target.value)} /></Field>
      <div className="row">
        {subject && <SubjectField label="Czego dotyczy" value={about} onChange={setAbout} />}
        <Field label="Z sezonu"><input type="number" required min={1900} max={2200} value={year} onChange={(e) => setYear(e.target.value)} /></Field>
      </div>
      <button className="primary" disabled={busy}>Zapisz wniosek</button>
    </form>
  )
}

/** The conclusions about one plant, species or event, and a place for another one. */
export function SeasonNotes({ about, onChanged }: { about: { plant_id: string } | { species_id: string } | { event_id: string }; onChanged?: () => void }) {
  const { calls } = useGarden()
  const { notes, error, busy, act } = useSeasonNotes()
  const [adding, setAdding] = useState(false)
  const [[key, id]] = Object.entries(about) as [['plant_id' | 'species_id' | 'event_id', string]]
  const own = notes?.filter((n) => n[key] === id)
  const change: Changing['act'] = async (action) => {
    const done = await act(action)
    if (done) onChanged?.()
    return done
  }
  return (
    <section className="season-notes">
      <h3>Wnioski na przyszły sezon</h3>
      {error ? <p>{error}</p> : !own ? <Loading /> : (
        <>
          {own.length === 0 && !adding && <p className="hint">Co zrobić inaczej za rok? Te uwagi zbierają się na stronie „Sezony” i nie są pracami do zrobienia.</p>}
          <ul className="entries">{own.map((n) => <NoteRow key={n.id} note={n} busy={busy} act={change}><small>z sezonu {n.year}</small></NoteRow>)}</ul>
          {adding ? (
            <NoteForm busy={busy} onSubmit={async (body) => (await change(() => calls.createSeasonNote({ ...body, ...about }))) && setAdding(false)} />
          ) : (
            <p><button type="button" onClick={() => setAdding(true)}>Dodaj wniosek</button></p>
          )}
        </>
      )}
    </section>
  )
}
