import { useCallback, useEffect, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { API_URL, api, type Connection } from '../api'
import { ConfirmButton, Failed, Loading, useAction, useToast } from '../ui'

const when = (time: string) => new Date(time).toLocaleString('pl-PL', { dateStyle: 'long', timeStyle: 'short' })
const MCP_URL = `${API_URL}/mcp`
const TRY = 'Jakie prace w moim ogrodzie są zaległe lub najbliższe? Na razie niczego nie zmieniaj.'

/** How to let Claude or ChatGPT into the gardens over MCP, and which ones are in. */
export function AgentPage() {
  const { busy, run } = useAction()
  const toast = useToast()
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

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(MCP_URL)
      toast('Adres skopiowany.')
    } catch {
      toast('Nie udało się skopiować. Zaznacz adres i skopiuj go ręcznie.')
    }
  }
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
        <h1>ChatGPT i Claude</h1>
        <p className="hint">
          Czat, któremu dasz dostęp, może zrobić w Twoich ogrodach prawie wszystko to, co Ty w aplikacji: czytać,
          zmieniać i usuwać, także na wielu roślinach naraz. To, co przeczyta, trafia do dostawcy tego czatu.
        </p>
      </section>
      <section>
        <h2>Połączone czaty</h2>
        {chats.length === 0 && <p className="hint">Żaden czat nie jest połączony.</p>}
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
        <h2>Adres serwera MCP</h2>
        <pre className="prompt">{MCP_URL}</pre>
        <div className="buttons">
          <button className="primary" onClick={copy}>Kopiuj adres</button>
        </div>
        <p className="hint">
          Czat łączy się raz, najwygodniej na komputerze. Przyciski mogą nazywać się trochę inaczej niż poniżej.
        </p>
      </section>
      <Steps title="Jak połączyć Claude">
        <li>Otwórz <a href="https://claude.ai/customize/connectors" target="_blank" rel="noreferrer">claude.ai/customize/connectors</a>.</li>
        <li>Naciśnij „+ Add”, a potem „Add custom connector”.</li>
        <li>Wpisz nazwę, na przykład Ogród, wklej adres i zostaw logowanie OAuth. Na koniec naciśnij „Add”.</li>
        <li>Na stronie Ogrodu naciśnij „Zezwól” i zaloguj się tym samym kontem Google co tutaj.</li>
        <li>W rozmowie naciśnij „+”, wybierz „Connectors” i włącz Ogród.</li>
      </Steps>
      <Steps title="Jak połączyć ChatGPT">
        <li>Otwórz <a href="https://chatgpt.com/plugins" target="_blank" rel="noreferrer">chatgpt.com/plugins</a>. Własne serwery zależą od planu.</li>
        <li>Naciśnij „+”, a potem „Add custom MCP server”.</li>
        <li>Wpisz nazwę, na przykład Ogród, a w polu „Server URL” wklej adres.</li>
        <li>Jako sposób logowania wybierz OAuth. Jeśli pojawi się pytanie o rejestrację klienta, wybierz CIMD.</li>
        <li>Potwierdź ostrzeżenie i naciśnij „Create as a plugin”, a potem zainstaluj wtyczkę.</li>
        <li>Na stronie Ogrodu naciśnij „Zezwól” i zaloguj się tym samym kontem Google co tutaj.</li>
        <li>W rozmowie wpisz @ i wybierz tę wtyczkę.</li>
      </Steps>
      <Steps title="Jak połączyć Claude Code">
        <li>W terminalu wpisz <code>claude mcp add --transport http ogrod {MCP_URL}</code></li>
        <li>W Claude Code wpisz <code>/mcp</code>, wybierz ogrod i zaloguj się w przeglądarce.</li>
      </Steps>
      <section>
        <h2>Na początek</h2>
        <p>Zapytaj czat: „{TRY}”</p>
        <p className="hint">Potem możesz poprosić na przykład:</p>
        <ul className="examples">
          <li>Dodaj do listy maliny, porzeczki i agrest z krótkim opisem pielęgnacji.</li>
          <li>Zaplanuj przycinanie i nawożenie krzewów na cały rok.</li>
          <li>Oznacz wszystkie zaległe podlewania jako zrobione dzisiaj.</li>
        </ul>
      </section>
    </main>
  )
}

const Steps = ({ title, children }: { title: string; children: ReactNode }) => (
  <section>
    <h2>{title}</h2>
    <ol className="examples numbered">{children}</ol>
  </section>
)
