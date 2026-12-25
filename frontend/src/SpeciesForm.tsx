import { type FormEvent, useState } from 'react'
import type { NewSpecies, PlantKind } from './api'
import { keys, PLANT_KINDS } from './labels'
import { Field } from './ui'

export function SpeciesForm({ initial, submitLabel, busy, onSubmit }: {
  initial?: NewSpecies
  submitLabel: string
  busy: boolean
  onSubmit: (species: NewSpecies) => void
}) {
  const [species, setSpecies] = useState<NewSpecies>(initial ?? { name: '', emoji: '🌱', kind: 'flower', notes: null })
  const set = (change: Partial<NewSpecies>) => setSpecies({ ...species, ...change })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit(species)
  }
  return (
    <form onSubmit={submit}>
      <div className="row">
        <Field label="Ikona">
          <input className="emoji-input" required maxLength={16} value={species.emoji} onChange={(e) => set({ emoji: e.target.value })} />
        </Field>
        <Field label="Nazwa">
          <input required maxLength={100} value={species.name} onChange={(e) => set({ name: e.target.value })} />
        </Field>
        <Field label="Rodzaj">
          <select value={species.kind} onChange={(e) => set({ kind: e.target.value as PlantKind })}>
            {keys(PLANT_KINDS).map((k) => <option key={k} value={k}>{PLANT_KINDS[k].label}</option>)}
          </select>
        </Field>
      </div>
      <Field label="Jak pielęgnować">
        <textarea rows={3} maxLength={4000} value={species.notes ?? ''} onChange={(e) => set({ notes: e.target.value || null })} />
      </Field>
      <button className="primary" disabled={busy}>{submitLabel}</button>
    </form>
  )
}
