import { type ReactNode, useState } from 'react'
import { Link } from 'react-router'
import type { Calendar, GardenEvent, Photo, Task } from './api'
import { fullDay, yearBefore } from './dates'
import { EVENT_ICON } from './Events'
import { useGarden } from './garden'
import { about, EVENT_ICONS, eventName, kindOf, plantName, plantOrSpecies } from './health'
import { count } from './labels'
import { SmallPicture } from './Photos'

/** So many are shown until the rest is opened. */
const SHOWN = 3

/** What was really done and happened on one day, with its photos. */
export interface Memories extends Pick<Calendar, 'plantings' | 'health' | 'events' | 'photos'> {
  day: string
  tasks: Task[]
}

/** Those of the same day a year before `day`. */
export async function loadMemories(calls: ReturnType<typeof useGarden>['calls'], day: string): Promise<Memories> {
  const then = yearBefore(day)
  const [{ plantings, health, events, photos }, tasks] = await Promise.all([calls.calendar(then, then), calls.doneOn(then)])
  // Photos of work may be from another day.
  const ofTasks = await Promise.all(tasks.map((t) => calls.photosOfTask(t.id)))
  return { day: then, tasks, plantings, health, events, photos: [...ofTasks.flat(), ...photos.filter((p) => !p.task_id)] }
}

/** A few memories under the work of a day; nothing when there are none. */
export function LastYear({ memories, onOpen }: { memories: Memories; onOpen: (entry: { task: Task } | { event: GardenEvent }) => void }) {
  const { garden } = useGarden()
  const [all, setAll] = useState(false)
  const { day, tasks, plantings, health, events, photos } = memories
  const row = (key: string, icon: string | undefined, name: string, details: string, photo: Photo | undefined, open: (content: ReactNode) => ReactNode) => (
    <li key={key} className="memory">
      {open(
        <>
          {photo ? <SmallPicture id={photo.id} /> : <span className="mark" aria-hidden="true">{icon}</span>}
          <span>{name}<small>{fullDay(day)}{details && `, ${details}`}</small></span>
        </>,
      )}
    </li>
  )
  const rows = [
    ...tasks.map((t) => {
      const { icon, label } = kindOf(t)
      return row(t.id, icon, label, [about(t, garden), t.notes].filter(Boolean).join(', '), photos.find((p) => p.task_id === t.id), (content) => (
        <button className="quiet" onClick={() => onOpen({ task: t })}>{content}</button>
      ))
    }),
    ...events.map((e) =>
      row(e.id, EVENT_ICON, e.name, [e.species_id && plantOrSpecies(garden, e), e.notes].filter(Boolean).join(', '), photos.find((p) => p.event_id === e.id), (content) => (
        <button className="quiet" onClick={() => onOpen({ event: e })}>{content}</button>
      )),
    ),
    ...health.map((e, i) =>
      row(`health-${i}`, EVENT_ICONS[e.kind], eventName(e), plantName(garden, e.plant_id, e.species_id), photos.find((p) => p.occurrence_id && p.occurrence_id === e.occurrence_id), (content) => (
        <Link to={`../zdrowie?${e.occurrence_id ? `wystapienie=${e.occurrence_id}` : `roslina=${e.plant_id ?? ''}`}`} relative="path">{content}</Link>
      )),
    ),
    ...plantings.map((p) => {
      const species = garden.species.find((s) => s.id === p.species_id)
      const photo = photos.find((f) => !f.occurrence_id && !f.event_id && (f.plant_id ? p.plant_ids.includes(f.plant_id) : f.species_id === p.species_id))
      const gallery = p.plant_ids.length === 1 ? `roslina=${p.plant_ids[0]}` : `gatunek=${p.species_id}`
      return row(p.species_id, species?.emoji, `Posadzono: ${species?.name}`, count(p.plant_ids.length, 'sztuka', 'sztuki', 'sztuk'), photo, (content) => (
        <Link to={`../zdjecia?${gallery}`} relative="path">{content}</Link>
      ))
    }),
  ]
  if (rows.length === 0) return null
  return (
    <div className="memories">
      <h3>Rok temu w ogrodzie</h3>
      <ul>{all ? rows : rows.slice(0, SHOWN)}</ul>
      {!all && rows.length > SHOWN && <button className="quiet" onClick={() => setAll(true)}>Pokaż więcej ({rows.length - SHOWN})</button>}
    </div>
  )
}
