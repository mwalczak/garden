import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'
import { agentPrompt, guideUrl } from '../agentPrompt'
import { API_URL, api, type AgentKey, type Connection } from '../api'
import { ConfirmButton, Failed, Loading, useAction, useToast } from '../ui'

const when = (time: string) => new Date(time).toLocaleString('pl-PL', { dateStyle: 'long', timeStyle: 'short' })
const MCP_URL = `${API_URL}/mcp`

function useCopy() {
  const toast = useToast()
  return async (text: string, done: string) => {
    try {
      await navigator.clipboard.writeText(text)
      toast(done)
    } catch {
      toast('Nie udało się skopiować. Zaznacz tekst i skopiuj go ręcznie.')
    }
  }
}

/** How to let Claude or ChatGPT into the gardens, and which ones are in. */
export function AgentPage() {
  const { busy, run } = useAction()
  const toast = useToast()
  const copy = useCopy()
  const [chats, setChats] = useState<Connection[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => {
    setError(null)
    api.connections().then(setChats, (e: Error) => setError(e.message))
  }, [])
  useEffect(() => {
    load()
    // The user connects a chat in another tab and comes back.
    window.addEventListener('focus', load)
    return () => window.removeEventListener('focus', load)
  }, [load])

  if (error && !chats) return <Failed message={error} retry={load} />
  if (!chats) return <Loading />

  const disconnect = (chat: Connection) =>
    run(async () => {
      await api.disconnect(chat.id)
      setChats((all) => all?.filter((c) => c.id !== chat.id) ?? null)
      toast(`${chat.name} nie ma już dostępu.`)
    })
  return (
    <main className="page settings">
      <section>
        <Link to="/">Twoje ogrody</Link>
        <h1>Agent AI</h1>
        <p className="hint">
          Połącz ogród z Claude lub ChatGPT. Czat może zrobić w Twoich ogrodach prawie wszystko to, co Ty w aplikacji,
          także na wielu roślinach naraz.
        </p>
      </section>
      <section>
        <h2>Połącz czat</h2>
        <p className="hint">Dodaj w czacie własny konektor (serwer MCP) z tym adresem:</p>
        <pre className="prompt">{MCP_URL}</pre>
        <div className="buttons">
          <button className="primary" onClick={() => copy(MCP_URL, 'Adres skopiowany.')}>Kopiuj adres</button>
        </div>
        <ul className="examples">
          <li><strong>Claude:</strong> w ustawieniach otwórz konektory i dodaj własny konektor.</li>
          <li><strong>ChatGPT:</strong> własne konektory wymagają trybu dewelopera i zależą od planu. Wybierz logowanie OAuth.</li>
          <li><strong>Claude Code:</strong> <code>claude mcp add --transport http ogrod {MCP_URL}</code>, a potem <code>/mcp</code>.</li>
        </ul>
        <p className="hint">Otworzy się strona Ogrodu. Wybierz „Zezwól” i zaloguj się tym samym kontem Google co tutaj.</p>
      </section>
      <section>
        <h2>Połączone czaty</h2>
        {chats.length === 0 && <p className="hint">Żaden czat nie ma dostępu do Twoich ogrodów.</p>}
        {chats.map((chat) => (
          <div key={chat.id} className="connection">
            <div>
              <strong>{chat.name}</strong>
              <p className="hint">
                Połączony: {when(chat.connected_at)}.{' '}
                {chat.last_used_at ? `Ostatnio użyty: ${when(chat.last_used_at)}.` : 'Jeszcze nieużywany.'}
              </p>
            </div>
            <ConfirmButton confirm="Odebrać dostęp?" disabled={busy} onConfirm={() => disconnect(chat)}>Rozłącz</ConfirmButton>
          </div>
        ))}
      </section>
      <section>
        <h2>O co możesz poprosić</h2>
        <ul className="examples">
          <li>Przetłumacz nazwy wszystkich roślin na polski.</li>
          <li>Dodaj do listy maliny, porzeczki i agrest z krótkim opisem pielęgnacji.</li>
          <li>Zaplanuj przycinanie i nawożenie krzewów na cały rok.</li>
          <li>Oznacz wszystkie zaległe podlewania jako zrobione dzisiaj.</li>
        </ul>
      </section>
      <KeySection />
    </main>
  )
}

/** The old way: a key inside a prompt, for agents that can't connect. Loaded only when opened. */
function KeySection() {
  const { busy, run } = useAction()
  const toast = useToast()
  const copy = useCopy()
  const [open, setOpen] = useState(false)
  const [agentKey, setAgentKey] = useState<AgentKey | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => {
    setError(null)
    api.agentKey().then(setAgentKey, (e: Error) => setError(e.message))
  }, [])
  useEffect(() => {
    if (open) load()
  }, [open, load])

  const reset = () =>
    run(async () => {
      setAgentKey(await api.resetAgentKey())
      toast('Nowy klucz gotowy. Stary już nie działa, więc wklej agentowi nowe polecenie.')
    })
  const key = agentKey?.key
  return (
    <section>
      <details className="old-key" onToggle={(e) => setOpen(e.currentTarget.open)}>
        <summary>Dawny sposób: klucz API</summary>
        <p className="hint">
          Dla agentów, których nie da się połączyć. Kto ma ten klucz, może zmieniać i usuwać Twoje ogrody. Jeśli mógł
          wyciec, zresetuj go: stary od razu przestanie działać.
        </p>
        {error ? <Failed message={error} retry={load} /> : !agentKey ? <Loading /> : (
          <>
            {key ? (
              <>
                <pre className="prompt">{agentPrompt(API_URL, key)}</pre>
                <div className="buttons">
                  <button onClick={() => copy(agentPrompt(API_URL, key), 'Polecenie skopiowane.')}>Kopiuj polecenie</button>
                  <button onClick={() => copy(key, 'Klucz skopiowany.')}>Kopiuj sam klucz</button>
                </div>
              </>
            ) : (
              <p>Tego klucza nie da się już pokazać. Zresetuj go, żeby dostać nowy.</p>
            )}
            <p className="hint">
              Utworzony: {when(agentKey.created_at)}.{' '}
              {agentKey.last_used_at ? `Ostatnio użyty: ${when(agentKey.last_used_at)}.` : 'Jeszcze nieużywany.'}{' '}
              Agent korzysta z <a href={guideUrl(API_URL)} target="_blank" rel="noreferrer">instrukcji dla agentów</a>, a
              pełny opis API jest w <a href={`${API_URL}/docs`} target="_blank" rel="noreferrer">dokumentacji</a>.
            </p>
            <div>
              <ConfirmButton confirm="Stary klucz przestanie działać. Zresetować?" disabled={busy} onConfirm={reset}>Resetuj klucz</ConfirmButton>
            </div>
          </>
        )}
      </details>
    </section>
  )
}
