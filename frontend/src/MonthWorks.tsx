import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { MonthWorks as Works } from './api'
import { monthTitle } from './dates'
import { useGarden } from './garden'
import { Dialog, Field, useAction } from './ui'

/** So many are shown until the rest is opened. */
const SHOWN = 2

/** Short hints on what to do in a month of every year, ticked off each year anew. */
export function MonthWorks({ month }: { month: string }) {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const [months, setMonths] = useState<Works[] | null>(null)
  const [editing, setEditing] = useState(false)
  const [open, setOpen] = useState(false)
  const load = useCallback(() => calls.months().then(setMonths), [calls])
  // Without them the calendar is still of use, so a failure only leaves them out.
  useEffect(() => void load().catch(() => {}), [load])
  useEffect(() => setOpen(false), [month])
  if (!months) return null

  const [year, number] = month.split('-').map(Number) as [number, number]
  const { works, done } = months.find((m) => m.month === number) ?? { works: [], done: [] }
  const isDone = (work: string) => done.some((d) => d.year === year && d.work === work)
  const tick = (work: string) =>
    run(async () => {
      const saved = await calls.tickWork(number, { year, work, done: !isDone(work) })
      setMonths((all) => all!.map((m) => (m.month === number ? saved : m)))
    })
  return (
    <div className="month-works">
      {works.length > 0 && (
        <>
          <h3>Prace bez ustalonego dnia <small aria-label={`zrobione ${works.filter(isDone).length} z ${works.length}`}>{works.filter(isDone).length}/{works.length}</small></h3>
          <ul>
            {works.slice(0, open ? undefined : SHOWN).map((work, i) => (
              <li key={i} className={isDone(work) ? 'done' : undefined}>
                <label><input type="checkbox" checked={isDone(work)} disabled={busy} onChange={() => tick(work)} /> <span className="name">{work}</span></label>
              </li>
            ))}
          </ul>
        </>
      )}
      {works.length > SHOWN && <button className="quiet" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Mniej' : `Więcej (${works.length - SHOWN})`}</button>}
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
      <p className="hint">To wskazówki na ten miesiąc w każdym roku. Nie mają dnia i nigdy nie są zaległe, a co roku odhaczasz je od nowa.</p>
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}
