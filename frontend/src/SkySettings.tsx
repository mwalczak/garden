import { type FormEvent, useState } from 'react'
import { api, type Garden, type Place } from './api'
import { useGarden } from './garden'
import { MAIN_PHASES } from './sky'
import { useAction } from './ui'

/** Where the garden is and when it rests; every change is saved at once. */
export function SkySettings() {
  const { garden, change } = useGarden()
  const { busy, run } = useAction()
  const [name, setName] = useState('')
  const [found, setFound] = useState<Place[] | null>(null)

  const save = (body: Partial<Pick<Garden, 'location' | 'rest_phases'>>) =>
    run(async () => {
      await api.updateGarden(garden.id, body)
      change((g) => ({ ...g, ...body }))
    })
  const search = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => setFound(await api.places(name)))
  }
  const choose = async ({ name: place, latitude, longitude, time_zone }: Place) => {
    if (!(await save({ location: { place, latitude, longitude, time_zone } }))) return
    setFound(null)
    setName('')
  }
  return (
    <div className="sky-settings">
      <p className="hint">
        {garden.location
          ? <>Miejscowość ogrodu: <strong>{garden.location.place}</strong>. Według niej liczone są wschody, zachody i godziny faz.</>
          : 'Wybierz miejscowość ogrodu albo większą w pobliżu, żeby widzieć w kalendarzu wschody i zachody Słońca i Księżyca.'}
      </p>
      <form className="row" onSubmit={search}>
        <input aria-label="Miejscowość" placeholder="Nazwa miejscowości" required minLength={2} maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
        <button disabled={busy}>Szukaj</button>
      </form>
      {found && (
        <ul className="places" aria-label="Znalezione miejscowości">
          {found.length === 0 && <li className="hint">Nie ma takiej miejscowości. Sprawdź pisownię albo wpisz większą w pobliżu.</li>}
          {found.map((p) => (
            <li key={`${p.latitude} ${p.longitude}`}>
              <button disabled={busy} onClick={() => void choose(p)}>{p.name}<small>{[p.region, p.country].filter(Boolean).join(', ')}</small></button>
            </li>
          ))}
          <li><small>Źródło: <a href="https://open-meteo.com/" target="_blank" rel="noreferrer">Open-Meteo</a>, <a href="https://www.geonames.org/" target="_blank" rel="noreferrer">GeoNames</a></small></li>
        </ul>
      )}
      <fieldset className="choices">
        <legend>Dni odpoczynku, bez siewu i sadzenia</legend>
        {MAIN_PHASES.map(({ id, icon, name: phase }) => (
          <label key={id} className="check">
            <input
              type="checkbox"
              checked={garden.rest_phases.includes(id)}
              disabled={busy}
              onChange={(e) => {
                const on = e.target.checked
                void save({ rest_phases: MAIN_PHASES.map((p) => p.id).filter((p) => (p === id ? on : garden.rest_phases.includes(p))) })
              }}
            />
            {icon} {phase}
          </label>
        ))}
      </fieldset>
    </div>
  )
}
