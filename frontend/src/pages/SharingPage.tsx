import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Sharing } from '../api'
import { useGarden } from '../garden'
import { ConfirmButton, Failed, Field, Loading, useAction, useToast } from '../ui'

export function SharingPage() {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const toast = useToast()
  const [sharing, setSharing] = useState<Sharing | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [email, setEmail] = useState('')

  const load = useCallback(async () => {
    setError(null)
    try {
      setSharing(await calls.sharing())
    } catch (e) {
      setError((e as Error).message)
    }
  }, [calls])
  useEffect(() => void load(), [load])

  if (error) return <Failed message={error} retry={load} />
  if (!sharing) return <Loading />

  const link = sharing.public_token && `${location.origin}/podglad/${sharing.public_token}`
  const act = (action: () => Promise<unknown>) =>
    run(async () => {
      await action()
      await load()
    })
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(link!)
      toast('Link skopiowany.')
    } catch {
      toast('Nie udało się skopiować. Zaznacz link i skopiuj go ręcznie.')
    }
  }
  const invite = async (e: FormEvent) => {
    e.preventDefault()
    if (await act(() => calls.invite(email.trim()))) setEmail('')
  }
  return (
    <main className="page settings">
      <section>
        <h2>Podgląd przez link</h2>
        <p className="hint">
          Każdy, kto ma link, zobaczy plan i kalendarz, bez logowania i bez możliwości zmian. Notatki pozostają ukryte.
        </p>
        {link ? (
          <>
            <div className="row link-row">
              <input readOnly aria-label="Link do podglądu" value={link} onFocus={(e) => e.target.select()} />
              <button className="primary" onClick={copy}>Kopiuj</button>
            </div>
            <div className="buttons">
              <a className="button" href={link} target="_blank" rel="noreferrer">Zobacz podgląd</a>
              <ConfirmButton confirm="Link przestanie działać. Wyłączyć?" disabled={busy} onConfirm={() => act(calls.closeLink)}>
                Wyłącz link
              </ConfirmButton>
            </div>
          </>
        ) : (
          <button className="primary" disabled={busy} onClick={() => act(calls.openLink)}>Włącz link</button>
        )}
      </section>
      <section>
        <h2>Współzarządzanie</h2>
        <p className="hint">
          Zaproszone osoby mogą zmieniać plan, rośliny i kalendarz. Tylko Ty możesz udostępniać i usunąć ogród. Nie
          wysyłamy zaproszeń e-mailem: daj znać tej osobie, żeby zalogowała się na {location.host} swoim kontem Google.
        </p>
        <form className="row" onSubmit={invite}>
          <Field label="Adres Gmail">
            <input required type="email" maxLength={254} value={email} onChange={(e) => setEmail(e.target.value)} placeholder="jan.kowalski@gmail.com" />
          </Field>
          <button className="primary" disabled={busy}>Dodaj</button>
        </form>
        <ul className="members">
          {sharing.members.map((m) => (
            <li key={m.id}>
              <span>{m.email}</span>
              <ConfirmButton confirm="Na pewno odebrać dostęp?" disabled={busy} onConfirm={() => act(() => calls.removeMember(m.id))}>
                Odbierz dostęp
              </ConfirmButton>
            </li>
          ))}
        </ul>
      </section>
    </main>
  )
}
