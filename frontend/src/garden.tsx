import { useCallback, useEffect, useMemo, useState } from 'react'
import { NavLink, Outlet, useOutletContext, useParams } from 'react-router'
import { api, type Garden } from './api'
import { Failed, Loading } from './ui'

export interface GardenContext {
  garden: Garden
  /** Changes the garden on screen; the caller saves the change through `calls`. */
  change: (update: (garden: Garden) => Garden) => void
  /** Loads the garden again, e.g. after a change failed to save. */
  reload: () => Promise<void>
  calls: ReturnType<typeof api.in>
}

export const useGarden = () => useOutletContext<GardenContext>()

export function GardenLayout() {
  const { gardenId = '' } = useParams()
  const [garden, setGarden] = useState<Garden | null>(null)
  const [error, setError] = useState<string | null>(null)

  const reload = useCallback(async () => {
    setError(null)
    try {
      setGarden(await api.garden(gardenId))
    } catch (e) {
      setError((e as Error).message)
    }
  }, [gardenId])
  useEffect(() => {
    setGarden(null)
    void reload()
  }, [reload])

  const calls = useMemo(() => api.in(gardenId), [gardenId])
  const change = useCallback((update: (g: Garden) => Garden) => setGarden((g) => g && update(g)), [])

  if (error && !garden) return <Failed message={error} retry={reload} />
  if (!garden) return <Loading />
  return (
    <>
      <nav className="tabs" aria-label="Ogród">
        <h1>{garden.name}</h1>
        <NavLink to="." end>Plan</NavLink>
        <NavLink to="kalendarz">Kalendarz</NavLink>
        <NavLink to="ustawienia">Ustawienia</NavLink>
      </nav>
      <Outlet context={{ garden, change, reload, calls } satisfies GardenContext} />
    </>
  )
}
