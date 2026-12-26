import { useCallback, useEffect, useState } from 'react'
import { Link, Navigate, Route, Routes } from 'react-router'
import { api, session, setOnSignedOut, type User } from './api'
import { GardenLayout, PublicLayout } from './garden'
import { AgentPage } from './pages/AgentPage'
import { CalendarPage } from './pages/CalendarPage'
import { GardensPage } from './pages/GardensPage'
import { HealthPage } from './pages/HealthPage'
import { PhotosPage } from './pages/PhotosPage'
import { PlanPage } from './pages/PlanPage'
import { PlantsPage } from './pages/PlantsPage'
import { ReportPage } from './pages/ReportPage'
import { SeasonsPage } from './pages/SeasonsPage'
import { SettingsPage } from './pages/SettingsPage'
import { SharingPage } from './pages/SharingPage'
import { SightingsPage } from './pages/SightingsPage'
import { SignInPage } from './pages/SignInPage'
import { Failed, Loading } from './ui'

export function App() {
  return (
    <Routes>
      <Route path="/podglad/:token" element={<PublicLayout />}>
        <Route index element={<PlanPage />} />
        <Route path="kalendarz" element={<CalendarPage />} />
      </Route>
      <Route path="*" element={<SignedInApp />} />
    </Routes>
  )
}

function SignedInApp() {
  const [user, setUser] = useState<User | null>(null)
  const [state, setState] = useState<'loading' | 'ready' | { error: string }>(session.exists() ? 'loading' : 'ready')

  const load = useCallback(() => {
    setState('loading')
    api.me().then(
      (me) => {
        setUser(me)
        setState('ready')
      },
      (e: Error) => setState(session.exists() ? { error: e.message } : 'ready'),
    )
  }, [])
  useEffect(() => {
    setOnSignedOut(() => setUser(null))
    if (session.exists()) load()
  }, [load])

  if (state === 'loading') return <Loading />
  if (state !== 'ready') return <Failed message={state.error} retry={load} />
  if (!user) return <SignInPage onSignIn={setUser} />

  const signOut = async () => {
    await api.signOut()
    setUser(null)
  }
  return (
    <>
      <header className="top">
        <Link to="/" className="brand">
          <img src="/icon.svg" alt="" width="28" height="28" /> Ogród
        </Link>
        <span className="who">{user.name ?? user.email}</span>
        <Link to="/agent" className="top-link">Agent AI</Link>
        <Link to="/zglos" className="top-link">Zgłoś problem</Link>
        <button className="quiet" onClick={signOut}>Wyloguj</button>
      </header>
      <Routes>
        <Route path="/" element={<GardensPage />} />
        <Route path="/agent" element={<AgentPage />} />
        <Route path="/ogrod/:gardenId" element={<GardenLayout />}>
          <Route index element={<PlanPage />} />
          <Route path="kalendarz" element={<CalendarPage />} />
          <Route path="rosliny" element={<PlantsPage />} />
          <Route path="sezony" element={<SeasonsPage />} />
          <Route path="zdjecia" element={<PhotosPage />} />
          <Route path="zdrowie" element={<HealthPage />} />
          <Route path="zwierzeta" element={<SightingsPage />} />
          <Route path="udostepnianie" element={<SharingPage />} />
          <Route path="ustawienia" element={<SettingsPage />} />
        </Route>
        <Route path="/zglos" element={<ReportPage />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </>
  )
}
