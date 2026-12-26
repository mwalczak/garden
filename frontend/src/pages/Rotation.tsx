import { useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api, type Bed, type Crop } from '../api'
import { BedDialog, CropDialog, CropLine, daysOf, type Entries, linked, RemoveBed, sizeOf } from '../Beds'
import { BED_ICON, plantsWithoutCrop, seasonsOf, STAGES, stateOf } from '../crops'
import { today } from '../dates'
import { useGarden } from '../garden'
import { Failed, Field, Loading, useAction } from '../ui'

const yearsOf = (crops: Crop[]) => [...new Set(crops.map((c) => c.year))]

/** What grew in each bed by year, and what is planned there. */
export function Rotation() {
  const { garden, calls } = useGarden()
  const { run } = useAction()
  const [params, setParams] = useSearchParams()
  const [data, setData] = useState<{ beds: Bed[]; entries: Entries } | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [changing, setChanging] = useState<(Partial<Bed> & { area_id: string }) | null>(null)
  const [open, setOpen] = useState<{ crop: Partial<Crop>; stored: boolean } | null>(null)
  const load = useCallback(
    () => Promise.all([calls.beds(), calls.tasks(), calls.events()]).then(
      ([beds, tasks, events]) => { setData({ beds, entries: { tasks, events } }); setError(null) },
      (e: Error) => setError(e.message),
    ),
    [calls],
  )
  useEffect(() => void load(), [load])
  if (error && !data) return <Failed message={error} retry={load} />
  if (!data) return <Loading />
  const { beds, entries } = data
  const show = (id: string) => setParams(id ? { widok: 'uprawy', miejsce: id } : { widok: 'uprawy' })
  const bed = beds.find((b) => b.id === params.get('miejsce'))
  const now = today()
  const year = Number(now.slice(0, 4))
  const areaOf = (b: Bed) => garden.areas.find((a) => a.id === b.area_id)?.name
  const add = garden.areas[0] && <button onClick={() => setChanging({ area_id: garden.areas[0]!.id })}>Dodaj skrzynię lub grządkę</button>
  const dialogs = (
    <>
      {changing && <BedDialog bed={changing} onClose={() => setChanging(null)} onSaved={(saved) => { setChanging(null); void load(); show(saved.id) }} />}
      {bed && open && <CropDialog bed={bed} {...open} entries={entries} onClose={() => setOpen(null)} onChanged={load} />}
    </>
  )
  if (!bed) {
    return (
      <>
        <p className="hint">Nazwij skrzynię, grządkę albo część szklarni i zapisuj, co w niej rosło. Przy planowaniu kolejnych nasadzeń zobaczysz wcześniejsze uprawy.</p>
        {garden.areas.length === 0 && <p>Najpierw dodaj część ogrodu w ustawieniach.</p>}
        <div className="buttons">{add}</div>
        {beds.map((b) => (
          <section key={b.id}>
            <h3>{BED_ICON} {b.name} <small>{areaOf(b)}</small></h3>
            {b.crops.length === 0 && <p className="hint">Nic jeszcze nie zapisano.</p>}
            {yearsOf(b.crops).slice(0, 4).map((y) => <p key={y}><strong>{y}</strong> <CropLine crops={b.crops.filter((c) => c.year === y)} /></p>)}
            <p><button onClick={() => show(b.id)}>Historia i plany</button></p>
          </section>
        ))}
        <RestYears />
        {dialogs}
      </>
    )
  }
  const plants = plantsWithoutCrop(garden, bed)
  return (
    <>
      <Field label="Miejsce">
        <select value={bed.id} onChange={(e) => show(e.target.value)}>
          <option value="">Wszystkie miejsca</option>
          {beds.map((b) => <option key={b.id} value={b.id}>{b.name}, {areaOf(b)}</option>)}
        </select>
      </Field>
      <p className="hint">
        {areaOf(bed)}{bed.place ? `, ${sizeOf(bed.place)}` : <>. Nie zaznaczono na planie. <Link to="..?narzedzie=grzadki" relative="path">Zaznacz</Link></>}
      </p>
      <div className="buttons">
        <button className="primary" onClick={() => setOpen({ crop: { year }, stored: false })}>Dodaj uprawę</button>
        <button onClick={() => setOpen({ crop: { year: year + 1 }, stored: false })}>Zaplanuj na {year + 1}</button>
        <button onClick={() => setChanging(bed)}>Zmień miejsce</button>
        <RemoveBed bed={bed} onRemove={() => run(async () => { await calls.deleteBed(bed.id); show(''); await load() })} />
      </div>
      {plants.length > 0 && (
        <section>
          <h3>Rosną tu na planie</h3>
          <ul className="entries">
            {plants.map((p) => (
              <li key={`${p.species_id} ${p.grown_from} ${p.grown_to}`} className="entry">
                <span className="entry-icon">{garden.species.find((s) => s.id === p.species_id)?.emoji}</span>
                <span>{garden.species.find((s) => s.id === p.species_id)?.name}{p.count > 1 && ` × ${p.count}`}<small>{daysOf(p) ?? 'data posadzenia nieznana'}</small></span>
                <button className="quiet" onClick={() => setOpen({ crop: { species_id: p.species_id, year: p.grown_from ? Number(p.grown_from.slice(0, 4)) : year, grown_from: p.grown_from, grown_to: p.grown_to }, stored: false })}>Dodaj do historii</button>
              </li>
            ))}
          </ul>
        </section>
      )}
      {bed.crops.length === 0 && <p>Nic jeszcze nie zapisano.</p>}
      {yearsOf(bed.crops).map((y) => (
        <section key={y}>
          <h3>{y}</h3>
          <ul className="entries">
            {bed.crops.filter((c) => c.year === y).map((c) => {
              const state = stateOf(c, now)
              return (
                <li key={c.id} className="entry">
                  <span className="entry-icon">{garden.species.find((s) => s.id === c.species_id)?.emoji}</span>
                  <span>
                    {garden.species.find((s) => s.id === c.species_id)?.name}{state === 'planned' && <span className="state"> planowane</span>}
                    <small>{[STAGES[c.stage], daysOf(c), seasonsOf(c)].filter(Boolean).join(', ')}</small>
                    {c.notes && <small className="note">{c.notes}</small>}
                    {linked(entries, c).map((e) => <small key={e.id}><Link to={`../kalendarz?dzien=${e.day}`} relative="path">{e.text}</Link></small>)}
                  </span>
                  <button className="quiet" onClick={() => setOpen({ crop: c, stored: true })}>Zmień</button>
                </li>
              )
            })}
          </ul>
        </section>
      ))}
      {dialogs}
    </>
  )
}

/** For how long the garden avoids the same crop in one place; saved at once. */
function RestYears() {
  const { garden, change } = useGarden()
  const { busy, run } = useAction()
  const save = (crop_rest_years: number) =>
    run(async () => {
      await api.updateGarden(garden.id, { crop_rest_years })
      change((g) => ({ ...g, crop_rest_years }))
    })
  return (
    <Field label="Ostrzegaj, gdy ta sama uprawa rosła w tym samym miejscu">
      <select value={garden.crop_rest_years} disabled={busy} onChange={(e) => void save(Number(e.target.value))}>
        <option value={0}>nigdy</option>
        {Array.from({ length: 10 }, (_, i) => i + 1).map((n) => <option key={n} value={n}>{n === 1 ? 'w poprzednim roku' : `w poprzednich ${n} latach`}</option>)}
      </select>
    </Field>
  )
}
