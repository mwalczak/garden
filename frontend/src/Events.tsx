import { type FormEvent, useEffect, useState } from 'react'
import type { GardenEvent, NewEvent, PhotoLinks } from './api'
import { fullDay } from './dates'
import { useGarden } from './garden'
import { linksOf, PhotoPicker, SubjectField, subjectOf } from './Photos'
import { Field } from './ui'

export const EVENT_ICON = '📌'

/** The entry of the calendar photos are to be in; a new one has its texts, and an id at once, so that it is never made twice. */
export type EventChoice = { id: string; made?: { name: string; /** Null: that of the photos. */ day: string | null; notes: string } } | null

/** Makes the chosen event when it is new. Gives what to set in the photos. */
export async function saveChoice(calls: ReturnType<typeof useGarden>['calls'], choice: EventChoice, shows: PhotoLinks, day: string): Promise<Pick<PhotoLinks, 'event_id'>> {
  if (choice?.made) {
    const { species_id = null, plant_id = null } = shows
    await calls.createEvent({ id: choice.id, ...choice.made, day: choice.made.day ?? day, notes: choice.made.notes.trim() || null, species_id, plant_id })
  }
  return { event_id: choice?.id ?? null }
}

/** Whether photos taken on a `day` are shown in the calendar as an event: one that is there already, or a new one. */
export function EventFields({ value, day, onChange }: { value: EventChoice; day: string; onChange: (choice: EventChoice) => void }) {
  const { calls } = useGarden()
  const [events, setEvents] = useState<GardenEvent[]>([])
  // Without the list a new one can still be made.
  useEffect(() => void calls.events().then((all) => setEvents(all.toReversed()), () => {}), [calls])
  const made = value?.made
  const fresh = () => ({ id: crypto.randomUUID(), made: { name: '', day: null, notes: '' } })
  const set = (change: Partial<NonNullable<typeof made>>) => onChange({ id: value!.id, made: { ...made!, ...change } })
  return (
    <>
      <label className="check">
        <input type="checkbox" checked={value !== null} onChange={(e) => onChange(e.target.checked ? fresh() : null)} />
        Pokaż w kalendarzu jako wydarzenie
      </label>
      {value && events.length > 0 && (
        <Field label="Wydarzenie">
          <select value={made ? '' : value.id} onChange={(e) => onChange(e.target.value ? { id: e.target.value } : fresh())}>
            <option value="">Nowe wydarzenie</option>
            {events.map((e) => <option key={e.id} value={e.id}>{fullDay(e.day)}: {e.name}</option>)}
          </select>
        </Field>
      )}
      {made && (
        <>
          <div className="row">
            <Field label="Nazwa wydarzenia"><input required maxLength={200} value={made.name} onChange={(e) => set({ name: e.target.value })} /></Field>
            <Field label="Dzień wydarzenia"><input type="date" required value={made.day ?? day} onChange={(e) => set({ day: e.target.value })} /></Field>
          </div>
          <Field label="Notatka do wydarzenia"><textarea rows={2} maxLength={4000} value={made.notes} onChange={(e) => set({ notes: e.target.value })} /></Field>
        </>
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
