import { type FormEvent, useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { MonthWorks as Works } from './api'
import { monthTitle } from './dates'
import { useGarden } from './garden'
import { Dialog, Field, useAction } from './ui'

/** Short hints on what to do in a month of every year, in two lines at most until opened. */
export function MonthWorks({ month }: { month: string }) {
  const { calls } = useGarden()
  const [months, setMonths] = useState<Works[] | null>(null)
  const [editing, setEditing] = useState(false)
  const load = useCallback(() => calls.months().then(setMonths), [calls])
  // Without them the calendar is still of use, so a failure only leaves them out.
  useEffect(() => void load().catch(() => {}), [load])
  if (!months) return null

  const number = Number(month.slice(5))
  const works = months.find((m) => m.month === number)?.works ?? []
  return (
    <div className="month-works">
      {works.length > 0 && <Hints key={month} works={works} />}
      <button className="quiet" onClick={() => setEditing(true)}>{works.length > 0 ? 'Zmień' : 'Dodaj prace na ten miesiąc'}</button>
      {editing && (
        <Dialog title={`Prace na ${monthTitle(month).split(' ')[0]}`} onClose={() => setEditing(false)}>
          <WorksForm
            works={works}
            onSave={async (next) => {
              await calls.setMonth(number, next)
              await load()
            }}
            onDone={() => setEditing(false)}
          />
        </Dialog>
      )}
    </div>
  )
}

function Hints({ works }: { works: string[] }) {
  const ref = useRef<HTMLParagraphElement>(null)
  const [open, setOpen] = useState(false)
  const [long, setLong] = useState(false)
  useLayoutEffect(() => {
    const text = ref.current
    if (!text || open) return
    const measure = () => setLong(text.scrollHeight > text.clientHeight + 1)
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(text)
    return () => observer.disconnect()
  }, [works, open])
  return (
    <>
      {open ? <ul>{works.map((work, i) => <li key={i}>{work}</li>)}</ul> : <p ref={ref}>{works.join(' · ')}</p>}
      {(long || open) && <button className="quiet" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Mniej' : 'Więcej'}</button>}
    </>
  )
}

function WorksForm({ works, onSave, onDone }: { works: string[]; onSave: (works: string[]) => Promise<void>; onDone: () => void }) {
  const { busy, run } = useAction()
  const [text, setText] = useState(works.join('\n'))
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (await run(() => onSave(text.split('\n').filter((line) => line.trim())))) onDone()
  }
  return (
    <form onSubmit={submit}>
      <Field label="Każda praca w osobnym wierszu">
        <textarea rows={6} placeholder="Np. Usuń z drzew zaschnięte owoce (mumie)" value={text} onChange={(e) => setText(e.target.value)} />
      </Field>
      <p className="hint">To wskazówki na ten miesiąc w każdym roku. Nie mają dnia i nigdy nie są zaległe.</p>
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}
