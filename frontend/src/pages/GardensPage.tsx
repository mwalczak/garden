import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { api, type GardenSummary } from '../api'
import { count, markCount } from '../labels'
import { Failed, Field, Loading, useAction } from '../ui'

export function GardensPage() {
  const [gardens, setGardens] = useState<GardenSummary[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => {
    setError(null)
    api.gardens().then(setGardens, (e: Error) => setError(e.message))
  }, [])
  useEffect(load, [load])

  if (error) return <Failed message={error} retry={load} />
  if (!gardens) return <Loading />
  return (
    <main className="page">
      {gardens.length > 0 && (
        <>
          <h1>Twoje ogrody</h1>
          <ul className="gardens">
            {gardens.map((g) => (
              <li key={g.id}>
                <Link to={`/ogrod/${g.id}`}>
                  <strong>{g.name}</strong>
                  <span>{markCount(g.plants)} na planie, {count(g.areas, 'część', 'części', 'części')}</span>
                  {g.role === 'member' && <span>Współzarządzasz{g.owner_name ? `, właściciel: ${g.owner_name}` : ''}</span>}
                </Link>
              </li>
            ))}
          </ul>
        </>
      )}
      <NewGarden first={gardens.length === 0} />
    </main>
  )
}

function NewGarden({ first }: { first: boolean }) {
  const navigate = useNavigate()
  const { busy, run } = useAction()
  const [name, setName] = useState('')
  const [area, setArea] = useState('Przed domem')
  const [width, setWidth] = useState(20)
  const [height, setHeight] = useState(12)

  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      const garden = await api.createGarden({ name, areas: [{ name: area, width, height }] })
      await navigate(`/ogrod/${garden.id}`)
    })
  }
  return (
    <form className="card new-garden" onSubmit={submit}>
      <h2>{first ? 'Załóż swój pierwszy ogród' : 'Nowy ogród'}</h2>
      <Field label="Nazwa ogrodu">
        <input required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} placeholder="np. Ogród za domem" />
      </Field>
      <p className="hint">Ogród składa się z części, na przykład przed i za domem. Zacznij od jednej, kolejne dodasz później.</p>
      <div className="row">
        <Field label="Pierwsza część">
          <input required maxLength={100} value={area} onChange={(e) => setArea(e.target.value)} />
        </Field>
        <Field label="Szerokość (m)">
          <input required type="number" min={1} max={200} value={width} onChange={(e) => setWidth(e.target.valueAsNumber)} />
        </Field>
        <Field label="Długość (m)">
          <input required type="number" min={1} max={200} value={height} onChange={(e) => setHeight(e.target.valueAsNumber)} />
        </Field>
      </div>
      <button className="primary" disabled={busy}>Załóż ogród</button>
    </form>
  )
}
