import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react'
import type { GardenEvent, NewEvent, Photo, PhotoLinks } from './api'
import { fullDay } from './dates'
import { useGarden } from './garden'
import { linksOf, PhotoPicker, Photos, SubjectField, subjectOf, useSendPhotos } from './Photos'
import { SeasonNotes } from './SeasonNotes'
import { signs } from './seasons'
import { ConfirmButton, Dialog, Field, useAction } from './ui'

export const EVENT_ICON = '📌'
export const SIGN_ICON = '🌱'

/** The entry of the calendar photos are to be in; a new one has its name, and an id at once, so that it is never made twice. */
export type EventChoice = { id: string; name?: string } | null

/** Makes the chosen event when it is new, with the day and the notes of its photos. Gives what to set in them. */
export async function saveChoice(calls: ReturnType<typeof useGarden>['calls'], choice: EventChoice, shows: PhotoLinks, day: string, notes: string | null): Promise<Pick<PhotoLinks, 'event_id'>> {
  if (choice?.name !== undefined) {
    const { species_id = null, plant_id = null } = shows
    await calls.createEvent({ id: choice!.id, name: choice!.name, day, notes, species_id, plant_id })
  }
  return { event_id: choice?.id ?? null }
}

/** Whether photos taken on a `day` are shown in the calendar as an event: one that is there already, or a new one. */
export function EventFields({ value, day, onChange }: { value: EventChoice; day: string; onChange: (choice: EventChoice) => void }) {
  const { calls } = useGarden()
  const [events, setEvents] = useState<GardenEvent[]>([])
  // Without the list a new one can still be made.
  useEffect(() => void calls.events().then((all) => setEvents(all.toReversed()), () => {}), [calls])
  const sameDay = events.filter((e) => e.day === day)
  const others = events.filter((e) => e.day !== day)
  const fresh = () => ({ id: crypto.randomUUID(), name: '' })
  return (
    <>
      <label className="check">
        <input type="checkbox" checked={value !== null} onChange={(e) => onChange(e.target.checked ? (sameDay[0] ? { id: sameDay[0].id } : fresh()) : null)} />
        Dodaj do kalendarza
      </label>
      {value && events.length > 0 && (
        <Field label="Wydarzenie">
          <select value={value.name === undefined ? value.id : ''} onChange={(e) => onChange(e.target.value ? { id: e.target.value } : fresh())}>
            <option value="">Nowe wydarzenie</option>
            {sameDay.length > 0 && <optgroup label="Z tego dnia">{sameDay.map((e) => <option key={e.id} value={e.id}>{e.name}</option>)}</optgroup>}
            {others.length > 0 && <optgroup label="Z innych dni">{others.map((e) => <option key={e.id} value={e.id}>{fullDay(e.day)}: {e.name}</option>)}</optgroup>}
          </select>
        </Field>
      )}
      {value?.name !== undefined && (
        <Field label="Nazwa wydarzenia"><input required maxLength={200} value={value.name} onChange={(e) => onChange({ id: value.id, name: e.target.value })} /></Field>
      )}
    </>
  )
}

/** One not in the calendar yet. It has its id at once, so that it is never made twice. */
export const newEvent = (day: string, first_sign = false): GardenEvent =>
  ({ id: crypto.randomUUID(), name: '', day, notes: null, species_id: null, plant_id: null, first_sign })

/** Adds an event, or changes one that is `stored`, with its photos and conclusions. */
export function EventDialog({ event, stored, onClose, onChanged }: {
  event: GardenEvent
  stored: boolean
  onClose: () => void
  /** Something is different now; `day` is there when the event was saved. */
  onChanged: (day?: string) => Promise<unknown> | void
}) {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const sendPhotos = useSendPhotos()
  const [photos, setPhotos] = useState<Photo[]>([])
  // When only the photos failed, trying again must not leave it as it was sent first.
  const kept = useRef(stored)
  const loadPhotos = useCallback(async () => {
    if (kept.current) setPhotos(await calls.photosOfEvent(event.id))
  }, [calls, event.id])
  useEffect(() => void loadPhotos().catch(() => {}), [loadPhotos])
  const act = (action: () => Promise<unknown>) =>
    run(async () => {
      await action()
      await loadPhotos()
      await onChanged()
    })
  const submit = async (body: NewEvent, files: File[]) => {
    const done = await run(async () => {
      await (kept.current ? calls.updateEvent(event.id, body) : calls.createEvent({ id: event.id, ...body }))
      kept.current = true
      await sendPhotos(files, body.day, { species_id: body.plant_id ? null : body.species_id, plant_id: body.plant_id, event_id: event.id })
      await onChanged(body.day)
    })
    if (done) onClose()
  }
  return (
    <Dialog title={stored ? 'Wydarzenie' : event.first_sign ? 'Pierwsza oznaka sezonu' : 'Dodaj wydarzenie'} onClose={onClose}>
      <Photos photos={photos} busy={busy} act={act} caption={(p) => (p.notes !== event.notes && p.notes) || ''} />
      <EventForm event={event} busy={busy} onSubmit={submit} />
      {stored && (
        <>
          <SeasonNotes about={{ event_id: event.id }} onChanged={() => void onChanged()} />
          <div className="dialog-foot">
            <ConfirmButton confirm="Na pewno usunąć? Zdjęcia zostaną." disabled={busy} onConfirm={async () => (await run(async () => { await calls.deleteEvent(event.id); await onChanged() })) && onClose()}>
              Usuń wydarzenie
            </ConfirmButton>
          </div>
        </>
      )}
    </Dialog>
  )
}

function EventForm({ event, busy, onSubmit }: { event: GardenEvent; busy: boolean; onSubmit: (body: NewEvent, photos: File[]) => void }) {
  const { calls } = useGarden()
  const [{ name, day, notes }, setTexts] = useState({ name: event.name, day: event.day, notes: event.notes ?? '' })
  const [first_sign, setFirstSign] = useState(event.first_sign)
  const [known, setKnown] = useState<string[]>([])
  // The names of past years are only a help.
  useEffect(() => void calls.events().then((all) => setKnown(signs(all).map((s) => s.name)), () => {}), [calls])
  const [subject, setSubject] = useState(subjectOf(event))
  const [photos, setPhotos] = useState<File[]>([])
  const set = (change: { name?: string; day?: string; notes?: string }) => setTexts((texts) => ({ ...texts, ...change }))
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const { species_id = null, plant_id = null } = linksOf(subject)
    onSubmit({ name, day, notes: notes.trim() || null, species_id, plant_id, first_sign }, photos)
  }
  return (
    <form onSubmit={submit}>
      <div className="row">
        <Field label="Nazwa"><input required maxLength={200} list={first_sign ? 'known-signs' : undefined} value={name} onChange={(e) => set({ name: e.target.value })} /></Field>
        <Field label="Dzień"><input type="date" required value={day} onChange={(e) => set({ day: e.target.value })} /></Field>
      </div>
      <label className="check">
        <input type="checkbox" checked={first_sign} onChange={(e) => setFirstSign(e.target.checked)} />
        Pierwsza oznaka sezonu
      </label>
      {first_sign && <p className="hint">Nazwij ją tak samo jak w innych latach, a daty porównają się na stronie „Sezony”.</p>}
      <datalist id="known-signs">{known.map((n) => <option key={n} value={n} />)}</datalist>
      <Field label="Notatka"><textarea rows={2} maxLength={4000} value={notes} onChange={(e) => set({ notes: e.target.value })} /></Field>
      <SubjectField label="Czego dotyczy" value={subject} onChange={setSubject} />
      <PhotoPicker label="Zdjęcia" files={photos} onChange={setPhotos} />
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}
