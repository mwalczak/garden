import { useEffect, useRef, useState } from 'react'
import { api, type User } from '../api'
import { useToast } from '../ui'

interface GoogleId {
  initialize(options: { client_id: string; callback: (response: { credential: string }) => void }): void
  renderButton(parent: HTMLElement, options: Record<string, string | number>): void
}
declare global {
  interface Window { google?: { accounts: { id: GoogleId } } }
}

let script: Promise<GoogleId> | undefined
/** Loads Google Identity Services once. */
function loadGoogle(): Promise<GoogleId> {
  script ??= new Promise((resolve, reject) => {
    const element = document.createElement('script')
    element.src = 'https://accounts.google.com/gsi/client?hl=pl'
    element.onload = () => (window.google ? resolve(window.google.accounts.id) : reject(new Error()))
    element.onerror = () => {
      script = undefined
      element.remove()
      reject(new Error())
    }
    document.head.append(element)
  })
  return script
}

export function SignInPage({ onSignIn }: { onSignIn: (user: User) => void }) {
  const button = useRef<HTMLDivElement>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const toast = useToast()

  useEffect(() => {
    let active = true
    async function show() {
      const { google_client_id } = await api.authConfig()
      if (!google_client_id) throw new Error('Logowanie przez Google nie jest jeszcze włączone na serwerze.')
      const google = await loadGoogle().catch(() => {
        throw new Error('Nie udało się wczytać logowania Google. Sprawdź połączenie lub blokadę skryptów.')
      })
      if (!active || !button.current) return
      google.initialize({
        client_id: google_client_id,
        callback: ({ credential }) => api.signIn(credential).then(onSignIn, (e: Error) => toast(e.message)),
      })
      google.renderButton(button.current, { theme: 'filled_black', size: 'large', shape: 'pill', text: 'continue_with', width: 280, locale: 'pl' })
    }
    show().catch((e: Error) => active && setProblem(e.message))
    return () => {
      active = false
    }
  }, [onSignIn, toast])

  return (
    <main className="sign-in">
      <img src="/icon.svg" alt="" width="64" height="64" />
      <h1>Ogród</h1>
      <p>Rozrysuj swój ogród na planie i pilnuj, co kiedy posadzić, podlać i przyciąć.</p>
      {problem ? <p className="problem" role="alert">{problem}</p> : <div ref={button} className="google" />}
    </main>
  )
}
