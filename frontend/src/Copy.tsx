import { useEffect, useRef, useState } from 'react'
import { ApiError, api, type Export } from './api'
import { useGarden } from './garden'
import { zip } from './zip'

/** How many pictures are fetched at once. */
const AT_ONCE = 4

/** A copy on its way. It is kept after an error, so that trying again goes on from there. */
interface Copy { data: Export; got: Map<string, Blob>; gone: Set<string> }

/** Lets the owner download the garden's data. The archive is put together here, in the browser, and is kept nowhere else. */
export function CopyOfGarden() {
  const { garden } = useGarden()
  const [photos, setPhotos] = useState(true)
  const [done, setDone] = useState<number | null>(null)
  const [message, setMessage] = useState<string | null>(null)
  const [copy, setCopy] = useState<Copy | null>(null)
  const stopped = useRef<AbortController>(null)
  useEffect(() => () => stopped.current?.abort(), [])

  const get = async (from: Copy | null) => {
    const { signal } = (stopped.current = new AbortController())
    setMessage(null)
    setDone(from ? from.got.size + from.gone.size : 0)
    let now = from
    try {
      now ??= { data: await api.exportGarden(garden.id, photos), got: new Map(), gone: new Set() }
      const { data, got, gone } = now
      setCopy(now)
      const left = data.pictures.filter((p) => !got.has(p.name) && !gone.has(p.name))
      const next = async () => {
        for (let picture = left.shift(); picture && !signal.aborted; picture = left.shift()) {
          try {
            got.set(picture.name, await api.exported(picture.path))
          } catch (e) {
            // Deleted in the meantime; the rest is still worth having.
            if (!(e instanceof ApiError && e.status === 404)) {
              left.length = 0
              throw e
            }
            gone.add(picture.name)
          }
          setDone(got.size + gone.size)
        }
      }
      const ends = await Promise.allSettled(Array.from({ length: AT_ONCE }, next))
      if (signal.aborted) return
      const failed = ends.find((end) => end.status === 'rejected')
      if (failed) throw failed.reason
      const files = data.files.map((f) => ({ name: f.name, content: new Blob([f.content]) }))
      const archive = await zip([...files, ...Array.from(got, ([name, content]) => ({ name, content }))], new Date(data.exported_at))
      if (signal.aborted) return
      save(archive, `ogrod-${data.exported_at.slice(0, 10)}.zip`)
      setCopy(null)
      setMessage(`Kopia gotowa: ${size(archive.size)}. Znajdziesz ją w pobranych plikach.${gone.size > 0 ? ` Pominięte pliki, których już nie ma w ogrodzie: ${gone.size}.` : ''}`)
    } catch (e) {
      const got = now && now.got.size > 0 ? ' To, co już pobrano, nie przepadło.' : ''
      setMessage(`Nie udało się pobrać kopii. ${e instanceof Error ? e.message : String(e)}${got}`)
    } finally {
      if (!signal.aborted) setDone(null)
    }
  }
  const stop = () => {
    stopped.current?.abort()
    setCopy(null)
    setDone(null)
  }
  const all = copy?.data.pictures.length ?? 0
  return (
    <>
      <p className="hint">
        Plan, strefy, rośliny, prace, dziennik, zdrowie, preparaty i sprzęt w tabelach CSV, a razem z powiązaniami w pliku JSON, spakowane w jeden plik ZIP.
        Kopia powstaje w tej przeglądarce, nie zmienia ogrodu i nie ma w niej kluczy dostępu.
      </p>
      <label className="check"><input type="checkbox" checked={photos} disabled={done !== null || copy !== null} onChange={(e) => setPhotos(e.target.checked)} /> Dołącz zdjęcia i dokumenty</label>
      {done !== null && (
        <p role="status">
          {all > 0 ? <><progress max={all} value={done} /> Pobrane pliki: {done} z {all}</> : 'Przygotowuję dane…'}
        </p>
      )}
      {message && <p role="status">{message}</p>}
      <div className="row">
        {done !== null ? <button type="button" onClick={stop}>Przerwij</button> : copy ? (
          <>
            <button type="button" onClick={() => void get(copy)}>Ponów</button>
            <button type="button" onClick={() => { setCopy(null); setMessage(null) }}>Zacznij od nowa</button>
          </>
        ) : <button type="button" onClick={() => void get(null)}>Pobierz kopię ogrodu</button>}
      </div>
    </>
  )
}

const size = (bytes: number) => (bytes < 1e6 ? `${Math.ceil(bytes / 1e3)} kB` : `${(bytes / 1e6).toFixed(1).replace('.', ',')} MB`)

function save(file: Blob, name: string) {
  const url = URL.createObjectURL(file)
  Object.assign(document.createElement('a'), { href: url, download: name }).click()
  // The browser needs it until the download has begun.
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}
