import { type FormEvent, useState } from 'react'
import type { Garden, NewTask, PhotoLinks, TaskKind } from './api'
import { today } from './dates'
import { findPlant } from './health'
import { keys, repeatChoices, repeatLabel, TASK_KINDS } from './labels'
import { linksOf, PhotoPicker, SubjectField, subjectOf } from './Photos'
import { sectionName } from './sections'
import { Field } from './ui'

/** Plans a task, or edits one. What a task is about is chosen only when it is made. */
export function TaskForm({ garden, initial, editing, busy, onSubmit }: {
  garden: Garden
  initial: Partial<NewTask>
  editing?: boolean
  busy: boolean
  /** `shows` says what is in the photos. */
  onSubmit: (task: NewTask, photos: File[], shows: PhotoLinks) => void
}) {
  const [task, setTask] = useState<NewTask>({
    kind: 'watering', notes: null, area_id: null, species_id: null, plant_id: null, due_on: today(), done_on: null,
    repeat_days: null, ...initial,
  })
  const [photos, setPhotos] = useState<File[]>([])
  // What the work is about, until something else is chosen.
  const [chosen, setChosen] = useState<string | null>(null)
  const subject = chosen ?? subjectOf(task)
  const set = (change: Partial<NewTask>) => setTask((t) => ({ ...t, ...change }))
  const target = task.plant_id ? `plant:${task.plant_id}` : task.species_id ? `species:${task.species_id}` : task.area_id ? `area:${task.area_id}` : task.section_id ? `section:${task.section_id}` : ''
  const setTarget = (value: string) => {
    const [type, id = null] = value.split(':')
    set({
      area_id: type === 'area' ? id : null,
      section_id: type === 'section' ? id : null,
      species_id: type === 'species' ? id : null,
      plant_id: type === 'plant' ? id : null,
    })
  }
  const planted = new Set(garden.plants.map((p) => p.species_id))
  const plant = findPlant(garden, initial.plant_id)
  const plantName = garden.species.find((s) => s.id === plant?.species_id)?.name
  const submit = (e: FormEvent) => {
    e.preventDefault()
    // Work already done was done on the day chosen, unless it is only being changed.
    onSubmit({ ...task, done_on: editing ? task.done_on : task.done_on && task.due_on }, photos, linksOf(subject))
  }
  return (
    <form onSubmit={submit}>
      <div className="row">
        <Field label="Praca">
          <select value={task.kind} onChange={(e) => set({ kind: e.target.value as TaskKind })}>
            {keys(TASK_KINDS).map((k) => <option key={k} value={k}>{TASK_KINDS[k].icon} {TASK_KINDS[k].label}</option>)}
          </select>
        </Field>
        <Field label="Dzień">
          <input type="date" required value={task.due_on} onChange={(e) => set({ due_on: e.target.value })} />
        </Field>
      </div>
      <div className="row">
        {!editing && (
          <Field label="Czego dotyczy">
            <select value={target} onChange={(e) => setTarget(e.target.value)}>
              <option value="">Cały ogród</option>
              {plant && <option value={`plant:${plant.id}`}>Tylko ta roślina: {plantName}</option>}
              <optgroup label="Część ogrodu">
                {garden.areas.map((a) => <option key={a.id} value={`area:${a.id}`}>{a.name}</option>)}
              </optgroup>
              {garden.sections.length > 0 && (
                <optgroup label="Strefa">
                  {garden.sections.map((s) => <option key={s.id} value={`section:${s.id}`}>{sectionName(s)}</option>)}
                </optgroup>
              )}
              <optgroup label="Wszystkie rośliny gatunku">
                {garden.species.filter((s) => planted.has(s.id)).map((s) => (
                  <option key={s.id} value={`species:${s.id}`}>{s.emoji} {s.name}</option>
                ))}
              </optgroup>
            </select>
          </Field>
        )}
        <Field label="Powtarzanie">
          <select value={task.repeat_days ?? ''} onChange={(e) => set({ repeat_days: e.target.value ? Number(e.target.value) : null })}>
            <option value="">bez powtarzania</option>
            {repeatChoices(task.repeat_days).map((d) => <option key={d} value={d}>{repeatLabel(d)}</option>)}
          </select>
        </Field>
      </div>
      <Field label="Notatka">
        <textarea rows={2} maxLength={4000} value={task.notes ?? ''} onChange={(e) => set({ notes: e.target.value || null })} />
      </Field>
      <PhotoPicker label="Zdjęcia" files={photos} onChange={setPhotos} />
      {photos.length > 0 && <SubjectField label="Przypisz do rośliny" value={subject} onChange={setChosen} />}
      {!editing && (
        <label className="check">
          <input type="checkbox" checked={task.done_on !== null} onChange={(e) => set({ done_on: e.target.checked ? task.due_on : null })} />
          Już zrobione tego dnia
        </label>
      )}
      <button className="primary" disabled={busy}>{editing ? 'Zapisz' : 'Dodaj do kalendarza'}</button>
    </form>
  )
}
