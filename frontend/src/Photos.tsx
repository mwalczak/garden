import { type FormEvent, useEffect, useMemo, useRef, useState } from 'react'
import type { Garden, Photo, PhotoLinks, Plant } from './api'
import { fullDay } from './dates'
import { type EventChoice, EventFields, saveChoice } from './Events'
import { useGarden } from './garden'
import { findPlant, plantName } from './health'
import { count } from './labels'
import { SectionField } from './Sections'
import { sectionName, sectionOf, suggestedSection } from './sections'
import { ConfirmButton, Dialog, Field, useToast } from './ui'

/** The API needs the session for a picture, so an `<img>` can't load it by itself. */
export function usePicture(id: string, size: 'small' | 'full'): string | null {
  const { calls } = useGarden()
  const [url, setUrl] = useState<string | null>(null)
  useEffect(() => {
    let made: string | null = null
    let current = true
    calls.picture(id, size).then(
      (blob) => {
        if (current) setUrl((made = URL.createObjectURL(blob)))
      },
      () => {},
    )
    return () => {
      current = false
      if (made) URL.revokeObjectURL(made)
    }
  }, [calls, id, size])
  return url
}

/** Sends photos of something just saved; says how many failed. */
export function useSendPhotos() {
  const { calls } = useGarden()
  const toast = useToast()
  return async (files: File[], day: string, shows: PhotoLinks, notes: string | null = null) => {
    const sent = await Promise.allSettled(files.map((f) => calls.addPhoto(f, day, shows, notes)))
    const failed = sent.filter((s) => s.status === 'rejected').length
    if (failed > 0) toast(`Zapisano, ale nie wysłano: ${count(failed, 'zdjęcie', 'zdjęcia', 'zdjęć')}. Dodaj je ponownie.`)
  }
}

/** Which plant or species is in a photo, as the value of a field: `plant:id`, `species:id`, or nothing. */
export const subjectOf = ({ plant_id, species_id }: PhotoLinks) => (plant_id ? `plant:${plant_id}` : species_id ? `species:${species_id}` : '')
export function linksOf(subject: string): Pick<PhotoLinks, 'plant_id' | 'species_id'> {
  const [type, id] = subject.split(':')
  return type === 'plant' ? { plant_id: id } : { species_id: id ?? null }
}

/** Chooses one plant, a whole species, or none. */
export function SubjectField({ label, value, onChange }: { label: string; value: string; onChange: (subject: string) => void }) {
  const { garden } = useGarden()
  const { plant_id, species_id } = linksOf(value)
  // What is in the archive is offered only when already chosen.
  const speciesId = species_id ?? findPlant(garden, plant_id)?.species_id
  return (
    <Field label={label}>
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">Cały ogród</option>
        {garden.species.filter((s) => !s.archived_at || speciesId === s.id).map((s) => (
          <SpeciesOptions key={s.id} garden={garden} id={s.id} name={`${s.emoji} ${s.name}`} chosen={value} />
        ))}
      </select>
    </Field>
  )
}

function SpeciesOptions({ garden, id, name, chosen }: { garden: Garden; id: string; name: string; chosen: string }) {
  const plants = garden.plants.filter((p) => p.species_id === id)
  // Which of several is meant is easier to tell with where it stands.
  const placed = (p: Plant) => [plantName(garden, p.id), ...[sectionOf(garden, p)].flatMap((s) => (s ? [sectionName(s)] : []))].join(', ')
  const archived = garden.archived_plants.find((p) => p.species_id === id && chosen === `plant:${p.id}`)
  return (
    <optgroup label={name}>
      <option value={`species:${id}`}>{name}{plants.length > 0 && ', cały gatunek'}</option>
      {plants.map((p) => <option key={p.id} value={`plant:${p.id}`}>{plants.length === 1 ? `${name}, ta na planie` : placed(p)}</option>)}
      {archived && <option value={chosen}>{plantName(garden, archived.id)}</option>}
    </optgroup>
  )
}

interface PhotosProps {
  photos: Photo[]
  busy: boolean
  /** Does something and loads the photos again; false when it failed. */
  act: (action: () => Promise<unknown>) => Promise<boolean>
  /** What to write under each. */
  caption?: (photo: Photo) => string
  /** Touching a photo chooses it instead of opening. */
  choice?: { chosen: string[]; onChoose: (id: string) => void }
}

/** Thumbnails that open the whole picture, where it can be changed. */
export function Photos({ photos, busy, act, caption, choice }: PhotosProps) {
  const { calls } = useGarden()
  const [open, setOpen] = useState<Photo | null>(null)
  if (photos.length === 0) return null
  const close = () => setOpen(null)
  return (
    <>
      <ul className="photos">
        {photos.map((p) => <li key={p.id}><Thumbnail photo={p} chosen={choice?.chosen.includes(p.id)} onOpen={() => (choice ? choice.onChoose(p.id) : setOpen(p))} />{caption && <small>{caption(p)}</small>}</li>)}
      </ul>
      {open && (
        <Dialog title="Edytuj zdjęcie" onClose={close}>
          <Picture photo={open} />
          <PhotoForm photo={open} busy={busy} onSubmit={async (body, event) => (await act(async () => calls.updatePhoto(open.id, { ...body, ...(event !== undefined && await saveChoice(calls, event, linksOf(subjectOf({ ...open, ...body })), body.taken_on ?? open.taken_on, body.notes ?? null)) }))) && close()} />
          <div className="dialog-foot">
            <ConfirmButton confirm="Usunąć? Przez 30 dni można przywrócić z kosza w aplikacji na telefon." disabled={busy} onConfirm={async () => (await act(() => calls.deletePhoto(open.id))) && close()}>
              Usuń zdjęcie
            </ConfirmButton>
          </div>
        </Dialog>
      )}
    </>
  )
}

function PhotoForm({ photo, busy, onSubmit }: { photo: Photo; busy: boolean; onSubmit: (body: Partial<Photo>, event?: EventChoice) => void }) {
  const [day, setDay] = useState(photo.taken_on)
  const [notes, setNotes] = useState(photo.notes ?? '')
  const { garden } = useGarden()
  const [subject, setSubject] = useState(subjectOf(photo))
  const [section, setSection] = useState(photo.section_id)
  const [event, setEvent] = useState<EventChoice>(photo.event_id ? { id: photo.event_id } : null)
  // What a label or symptoms are of is known already.
  const free = !photo.product_id && !photo.occurrence_id && !photo.check_id
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ taken_on: day, notes: notes.trim() || null, ...(subject !== subjectOf(photo) && linksOf(subject)), ...(section !== photo.section_id && { section_id: section }) }, event?.id === (photo.event_id ?? undefined) ? undefined : event)
  }
  return (
    <form onSubmit={submit}>
      {free && <SubjectField label="Przypisz do rośliny" value={subject} onChange={(next) => {
        setSection(suggestedSection(garden, section, linksOf(subject).plant_id, linksOf(next).plant_id))
        setSubject(next)
      }} />}
      {!photo.product_id && <SectionField value={section} onChange={setSection} />}
      <div className="row">
        <Field label="Data wykonania zdjęcia"><input type="date" required value={day} onChange={(e) => setDay(e.target.value)} /></Field>
        <Field label="Opis zdjęcia"><input maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} /></Field>
      </div>
      {!photo.product_id && !photo.task_id && <EventFields value={event} day={day} onChange={setEvent} />}
      <button className="primary" disabled={busy}>Zapisz zmiany</button>
    </form>
  )
}

/** Loaded only once it is near the screen, since there can be hundreds. */
function Thumbnail({ photo, chosen, onOpen }: { photo: Photo; chosen?: boolean; onOpen: () => void }) {
  const button = useRef<HTMLButtonElement>(null)
  const [near, setNear] = useState(false)
  useEffect(() => {
    const observer = new IntersectionObserver(([entry]) => entry?.isIntersecting && setNear(true), { rootMargin: '300px' })
    observer.observe(button.current!)
    return () => observer.disconnect()
  }, [])
  return (
    <button ref={button} type="button" aria-pressed={chosen} aria-label={`${chosen === undefined ? 'Pokaż' : 'Wybierz'} zdjęcie, ${fullDay(photo.taken_on)}`} onClick={onOpen}>
      {near && <SmallPicture id={photo.id} />}
    </button>
  )
}

export function SmallPicture({ id }: { id: string }) {
  const url = usePicture(id, 'small')
  return url && <img src={url} alt="" />
}

function Picture({ photo }: { photo: Photo }) {
  const url = usePicture(photo.id, 'full')
  return (
    <div className="picture" style={{ aspectRatio: `${photo.width} / ${photo.height}` }}>
      {url && <img src={url} alt="" />}
    </div>
  )
}

/** Photos chosen to be sent with a form; when `single`, a new one takes the place of the last. */
export function PhotoPicker({ label, files, single = false, onChange }: {
  label: string
  files: File[]
  single?: boolean
  onChange: (files: File[]) => void
}) {
  const previews = useMemo(() => files.map((f) => URL.createObjectURL(f)), [files])
  useEffect(() => () => previews.forEach((url) => URL.revokeObjectURL(url)), [previews])
  return (
    <fieldset className="choices">
      <legend>{label}</legend>
      <ul className="files">
        {files.map((f, i) => (
          <li key={previews[i]}>
            <img src={previews[i]} alt="" />
            <span className="file-name">{f.name}</span>
            <button type="button" className="icon" aria-label={`Usuń ${f.name}`} onClick={() => onChange(files.filter((_, j) => j !== i))}>✕</button>
          </li>
        ))}
      </ul>
      <label className="button file-button">
        {single && files.length > 0 ? 'Zmień zdjęcie' : 'Dodaj zdjęcie'}
        <input
          type="file"
          accept="image/jpeg,image/png,image/webp"
          multiple={!single}
          onChange={(e) => {
            const chosen = [...(e.target.files ?? [])]
            onChange(single ? (chosen.length > 0 ? chosen : files) : [...files, ...chosen])
            e.target.value = ''
          }}
        />
      </label>
    </fieldset>
  )
}
