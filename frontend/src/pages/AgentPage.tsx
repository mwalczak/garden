import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'
import { agentPrompt, guideUrl } from '../agentPrompt'
import { API_URL, api, type AgentKey } from '../api'
import { ConfirmButton, Failed, Loading, useAction, useToast } from '../ui'

const when = (time: string) => new Date(time).toLocaleString('pl-PL', { dateStyle: 'long', timeStyle: 'short' })

/** The user's key for AI agents, inside a prompt ready to paste, with a way to reset it. */
export function AgentPage() {
  const { busy, run } = useAction()
  const toast = useToast()
  const [agentKey, setAgentKey] = useState<AgentKey | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => {
    setError(null)
    api.agentKey().then(setAgentKey, (e: Error) => setError(e.message))
  }, [])
  useEffect(load, [load])

  if (error) return <Failed message={error} retry={load} />
  if (!agentKey) return <Loading />

  const copy = async (text: string, done: string) => {
    try {
      await navigator.clipboard.writeText(text)
      toast(done)
    } catch {
      toast('Nie udało się skopiować. Zaznacz tekst i skopiuj go ręcznie.')
    }
  }
  const reset = () =>
    run(async () => {
      setAgentKey(await api.resetAgentKey())
      toast('Nowy klucz gotowy. Stary już nie działa, więc wklej agentowi nowe polecenie.')
    })
  const { key } = agentKey
  return (
    <main className="page settings">
      <section>
        <Link to="/">Twoje ogrody</Link>
        <h1>Agent AI</h1>
        <p className="hint">
          Agent AI może zrobić w Twoich ogrodach prawie wszystko to, co Ty w aplikacji, także na wielu roślinach naraz.
          Skopiuj polecenie i wklej je agentowi, który może wysyłać zapytania do internetu, na przykład Claude Code.
        </p>
      </section>
      <section>
        <h2>Polecenie dla agenta</h2>
        {key ? (
          <>
            <p className="hint">Twój klucz już w nim jest.</p>
            <pre className="prompt">{agentPrompt(API_URL, key)}</pre>
            <div className="buttons">
              <button className="primary" onClick={() => copy(agentPrompt(API_URL, key), 'Polecenie skopiowane.')}>Kopiuj polecenie</button>
              <button onClick={() => copy(key, 'Klucz skopiowany.')}>Kopiuj sam klucz</button>
            </div>
          </>
        ) : (
          <p>Tego klucza nie da się już pokazać. Zresetuj go, żeby dostać nowy.</p>
        )}
      </section>
      <section>
        <h2>O co możesz poprosić</h2>
        <ul className="examples">
          <li>Przetłumacz nazwy wszystkich roślin na polski.</li>
          <li>Dodaj do listy maliny, porzeczki i agrest z krótkim opisem pielęgnacji.</li>
          <li>Zaplanuj przycinanie i nawożenie krzewów na cały rok.</li>
          <li>Oznacz wszystkie zaległe podlewania jako zrobione dzisiaj.</li>
        </ul>
        <p className="hint">
          Agent korzysta z <a href={guideUrl(API_URL)} target="_blank" rel="noreferrer">instrukcji dla agentów</a>, a
          pełny opis API jest w <a href={`${API_URL}/docs`} target="_blank" rel="noreferrer">dokumentacji</a>.
        </p>
      </section>
      <section>
        <h2>Klucz</h2>
        <p className="hint">
          Kto ma ten klucz, może zmieniać i usuwać Twoje ogrody. Wklejaj go tylko agentom, którym ufasz. Jeśli mógł
          wyciec, zresetuj go: stary od razu przestanie działać.
        </p>
        <p className="hint">
          Utworzony: {when(agentKey.created_at)}.{' '}
          {agentKey.last_used_at ? `Ostatnio użyty: ${when(agentKey.last_used_at)}.` : 'Jeszcze nieużywany.'}
        </p>
        <ConfirmButton confirm="Stary klucz przestanie działać. Zresetować?" disabled={busy} onConfirm={reset}>Resetuj klucz</ConfirmButton>
      </section>
    </main>
  )
}
