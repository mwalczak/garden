import { type FormEvent, useEffect, useState } from 'react'
import type { GardenEvent, NewEvent, PhotoLinks } from './api'
import { fullDay } from './dates'
import { useGarden } from './garden'
import { linksOf, PhotoPicker, SubjectField, subjectOf } from './Photos'
import { Field } from './ui'

export const EVENT_ICON = '📌'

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

/** Changes an event that is in the calendar, and adds photos to it. */
export function EventForm({ event, busy, onSubmit }: { event: GardenEvent; busy: boolean; onSubmit: (body: NewEvent, photos: File[]) => void }) {
  const [{ name, day, notes }, setTexts] = useState({ name: event.name, day: event.day, notes: event.notes ?? '' })
  const [subject, setSubject] = useState(subjectOf(event))
  const [photos, setPhotos] = useState<File[]>([])
  const set = (change: { name?: string; day?: string; notes?: string }) => setTexts((texts) => ({ ...texts, ...change }))
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const { species_id = null, plant_id = null } = linksOf(subject)
    onSubmit({ name, day, notes: notes.trim() || null, species_id, plant_id }, photos)
  }
  return (
    <form onSubmit={submit}>
      <div className="row">
        <Field label="Nazwa"><input required maxLength={200} value={name} onChange={(e) => set({ name: e.target.value })} /></Field>
        <Field label="Dzień"><input type="date" required value={day} onChange={(e) => set({ day: e.target.value })} /></Field>
      </div>
      <Field label="Notatka"><textarea rows={2} maxLength={4000} value={notes} onChange={(e) => set({ notes: e.target.value })} /></Field>
      <SubjectField label="Czego dotyczy" value={subject} onChange={setSubject} />
      <PhotoPicker label="Zdjęcia" files={photos} onChange={setPhotos} />
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}
