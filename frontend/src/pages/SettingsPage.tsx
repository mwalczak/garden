import { type FormEvent, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { api, type Area, type NewArea, type NewSpecies, type Species } from '../api'
import { CopyOfGarden } from '../Copy'
import { useGarden } from '../garden'
import { checkArchive } from '../health'
import { PLANT_KINDS, markCount } from '../labels'
import { SkySettings } from '../SkySettings'
import { SpeciesForm } from '../SpeciesForm'
import { ConfirmButton, Dialog, Field, useAction } from '../ui'

export function SettingsPage() {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const navigate = useNavigate()
  const [name, setName] = useState(garden.name)

  const rename = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      await api.updateGarden(garden.id, { name })
      change((g) => ({ ...g, name: name.trim() }))
    })
  }
  const remove = () =>
    run(async () => {
      await api.deleteGarden(garden.id)
      await navigate('/')
    })
  const leave = () =>
    run(async () => {
      await calls.leave()
      await navigate('/')
    })
  return (
    <main className="page settings">
      <section>
        <h2>Nazwa ogrodu</h2>
        <form className="row" onSubmit={rename}>
          <input aria-label="Nazwa ogrodu" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
          <button disabled={busy || name.trim() === garden.name}>Zapisz</button>
        </form>
      </section>
      <section>
        <h2>Słońce i Księżyc</h2>
        <SkySettings />
      </section>
      <section>
        <h2>Części ogrodu</h2>
        {garden.areas.map((a) => <AreaRow key={`${a.id}-${a.name}-${a.width}-${a.height}`} area={a} />)}
        <NewAreaRow key={garden.areas.length} />
      </section>
      <SpeciesList />
      <section>
        <h2>Pomysły i błędy</h2>
        <p className="hint">Coś nie działa albo czegoś brakuje w aplikacji? Napisz nam.</p>
        <Link className="button" to="/zglos">Zgłoś problem lub pomysł</Link>
      </section>
      {garden.role === 'owner' && (
        <section>
          <h2>Kopia ogrodu</h2>
          <CopyOfGarden />
        </section>
      )}
      {garden.role === 'owner' ? (
        <section>
          <h2>Usunięcie ogrodu</h2>
          <p className="hint">Usuwa plan, rośliny i cały kalendarz. Tego nie da się cofnąć.</p>
          <ConfirmButton confirm={`Na pewno usunąć „${garden.name}”?`} disabled={busy} onConfirm={remove}>Usuń ogród</ConfirmButton>
        </section>
      ) : (
        <section>
          <h2>Współzarządzanie</h2>
          <p className="hint">Ten ogród należy do kogoś innego. Po rezygnacji wrócisz do niego tylko na zaproszenie właściciela.</p>
          <ConfirmButton confirm="Na pewno zrezygnować?" disabled={busy} onConfirm={leave}>Zrezygnuj z dostępu</ConfirmButton>
        </section>
      )}
    </main>
  )
}

function AreaFields({ value, onChange }: { value: NewArea; onChange: (area: NewArea) => void }) {
  return (
    <>
      <Field label="Nazwa">
        <input required maxLength={100} value={value.name} onChange={(e) => onChange({ ...value, name: e.target.value })} />
      </Field>
      <Field label="Szerokość (m)">
        <input required type="number" min={1} max={200} value={value.width} onChange={(e) => onChange({ ...value, width: e.target.valueAsNumber })} />
      </Field>
      <Field label="Długość (m)">
        <input required type="number" min={1} max={200} value={value.height} onChange={(e) => onChange({ ...value, height: e.target.valueAsNumber })} />
      </Field>
    </>
  )
}

function AreaRow({ area }: { area: Area }) {
  const { garden, reload, calls } = useGarden()
  const { busy, run } = useAction()
  const [value, setValue] = useState<NewArea>({ name: area.name, width: area.width, height: area.height })
  const changed = value.name !== area.name || value.width !== area.width || value.height !== area.height
  const plants = garden.plants.filter((p) => p.area_id === area.id).length
  const save = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      await calls.updateArea(area.id, value)
      await reload()
    })
  }
  const remove = () =>
    run(async () => {
      await calls.deleteArea(area.id)
      await reload()
    })
  return (
    <form className="row area-row" onSubmit={save}>
      <AreaFields value={value} onChange={setValue} />
      <button disabled={busy || !changed}>Zapisz</button>
      <ConfirmButton confirm={plants ? `Usunąć z: ${markCount(plants)}?` : 'Na pewno?'} disabled={busy} onConfirm={remove}>Usuń</ConfirmButton>
    </form>
  )
}

function NewAreaRow() {
  const { reload, calls } = useGarden()
  const { busy, run } = useAction()
  const [value, setValue] = useState<NewArea>({ name: '', width: 10, height: 8 })
  const add = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      await calls.createArea(value)
      await reload()
    })
  }
  return (
    <form className="row area-row new" onSubmit={add}>
      <AreaFields value={value} onChange={setValue} />
      <button className="primary" disabled={busy}>Dodaj część</button>
    </form>
  )
}

function SpeciesList() {
  const { garden, change, calls } = useGarden()
  const { busy, run } = useAction()
  const [editing, setEditing] = useState<Species | 'new' | null>(null)
  const used = new Map<string, number>()
  // Those in the archive keep it on the list too.
  const kept = new Set(garden.archived_plants.map((p) => p.species_id))
  for (const p of garden.plants) used.set(p.species_id, (used.get(p.species_id) ?? 0) + 1)

  const put = (species: Species) =>
    change((g) => ({
      ...g,
      species: [...g.species.filter((s) => s.id !== species.id), species].sort((a, b) => a.name.localeCompare(b.name, 'pl')),
    }))
  const save = (body: NewSpecies) =>
    run(async () => {
      if (editing === 'new') checkArchive(garden, body.name)
      put(editing === 'new' ? await calls.createSpecies(body) : await calls.updateSpecies((editing as Species).id, body))
      setEditing(null)
    })
  const remove = (id: string) =>
    run(async () => {
      await calls.deleteSpecies(id)
      change((g) => ({ ...g, species: g.species.filter((s) => s.id !== id) }))
      setEditing(null)
    })
  return (
    <section>
      <h2>Lista roślin</h2>
      <p className="hint">Z tej listy wybierasz, sadząc na planie. Zmiana nazwy lub ikony zmienia wszystkie sztuki na planie. Rośliny, których już nie masz, przeniesiesz do archiwum w zakładce <Link to="../rosliny" relative="path">Rośliny</Link>.</p>
      <ul className="species-list">
        {garden.species.filter((s) => !s.archived_at).map((s) => (
          <li key={s.id}>
            <button onClick={() => setEditing(s)}>
              <span>{s.emoji}</span> {s.name}
              <small>{PLANT_KINDS[s.kind].label}{used.has(s.id) ? `, na planie: ${used.get(s.id)}` : ''}</small>
            </button>
          </li>
        ))}
      </ul>
      <button className="primary" onClick={() => setEditing('new')}>Dodaj roślinę</button>
      {editing && (
        <Dialog title={editing === 'new' ? 'Nowa roślina' : editing.name} onClose={() => setEditing(null)}>
          <SpeciesForm initial={editing === 'new' ? undefined : editing} submitLabel="Zapisz" busy={busy} onSubmit={save} />
          {editing !== 'new' && !used.has(editing.id) && !kept.has(editing.id) && (
            <div className="dialog-foot">
              <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => remove(editing.id)}>Usuń z listy</ConfirmButton>
            </div>
          )}
        </Dialog>
      )}
    </section>
  )
}
