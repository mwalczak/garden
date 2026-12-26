import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, NavLink, Outlet, useOutletContext, useParams } from 'react-router'
import { api, type Garden } from './api'
import { Failed, Loading } from './ui'

export interface GardenContext {
  garden: Garden
  /** Changes the garden on screen; the caller saves the change through `calls`. */
  change: (update: (garden: Garden) => Garden) => void
  /** Loads the garden again, e.g. after a change failed to save. */
  reload: () => Promise<void>
  calls: ReturnType<typeof api.in>
  /** Seen through the public link: nothing can be changed. */
  readOnly: boolean
}

export const useGarden = () => useOutletContext<GardenContext>()

/** Loads a garden, and again when the user comes back to the page, since others may be changing it too. */
function useLoadedGarden(fetchGarden: () => Promise<Garden>) {
  const [garden, setGarden] = useState<Garden | null>(null)
  const [error, setError] = useState<string | null>(null)
  const reload = useCallback(async () => {
    setError(null)
    try {
      setGarden(await fetchGarden())
    } catch (e) {
      setError((e as Error).message)
    }
  }, [fetchGarden])
  useEffect(() => {
    setGarden(null)
    void reload()
    const back = () => document.visibilityState === 'visible' && void reload()
    document.addEventListener('visibilitychange', back)
    return () => document.removeEventListener('visibilitychange', back)
  }, [reload])
  const change = useCallback((update: (g: Garden) => Garden) => setGarden((g) => g && update(g)), [])
  return { garden, error, reload, change }
}

export function GardenLayout() {
  const { gardenId = '' } = useParams()
  const { garden, error, reload, change } = useLoadedGarden(useCallback(() => api.garden(gardenId), [gardenId]))
  const calls = useMemo(() => api.in(gardenId), [gardenId])

  if (error && !garden) return <Failed message={error} retry={reload} />
  if (!garden) return <Loading />
  return (
    <>
      <nav className="tabs" aria-label="Ogród">
        <h1>{garden.name}</h1>
        <NavLink to="." end>Plan</NavLink>
        <NavLink to="rosliny">Rośliny</NavLink>
        <NavLink to="kalendarz">Kalendarz</NavLink>
        <NavLink to="sezony">Sezony</NavLink>
        <NavLink to="zdjecia">Zdjęcia</NavLink>
        <NavLink to="zdrowie">Zdrowie</NavLink>
        <NavLink to="zwierzeta">Zwierzęta</NavLink>
        {garden.role === 'owner' && <NavLink to="udostepnianie">Udostępnianie</NavLink>}
        <NavLink to="ustawienia">Ustawienia</NavLink>
      </nav>
      <Outlet context={{ garden, change, reload, calls, readOnly: false } satisfies GardenContext} />
    </>
  )
}

/** A garden behind a public link, for anyone. */
export function PublicLayout() {
  const { token = '' } = useParams()
  const source = useMemo(() => api.public(token), [token])
  const { garden, error, reload, change } = useLoadedGarden(source.garden)
  // The pages hide everything else when read-only, and the API would refuse it anyway.
  const calls = useMemo(() => ({ ...api.in(''), calendar: source.calendar }), [source])
  return (
    <>
      <meta name="robots" content="noindex" />
      <header className="top">
        <Link to="/" className="brand">
          <img src="/icon.svg" alt="" width="28" height="28" /> Ogród
        </Link>
        <span>Podgląd</span>
      </header>
      {!garden && (error ? <Failed message="Ten link nie działa. Mógł zostać wyłączony." retry={reload} /> : <Loading />)}
      {garden && (
        <>
          <nav className="tabs" aria-label="Ogród">
            <h1>{garden.name}</h1>
            <NavLink to="." end>Plan</NavLink>
            <NavLink to="kalendarz">Kalendarz</NavLink>
          </nav>
          <Outlet context={{ garden, change, reload, calls, readOnly: true } satisfies GardenContext} />
        </>
      )}
    </>
  )
}
