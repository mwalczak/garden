import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { MonthWork, MonthWorks as Works } from './api'
import { monthTitle } from './dates'
import { useGarden } from './garden'
import { worksOf } from './months'
import { ConfirmButton, Dialog, Field, useAction } from './ui'

/** So many are shown until the rest is opened. */
const SHOWN = 2

/** Short hints on what to do in a month, once or every year, ticked off each year anew. */
export function MonthWorks({ month }: { month: string }) {
  const { calls } = useGarden()
  const { busy, run } = useAction()
  const [months, setMonths] = useState<Works[] | null>(null)
  /** The work being changed, or a new one. */
  const [editing, setEditing] = useState<MonthWork | 'new' | null>(null)
  const [open, setOpen] = useState(false)
  const load = useCallback(() => calls.months().then(setMonths), [calls])
  // Without them the calendar is still of use, so a failure only leaves them out.
  useEffect(() => void load().catch(() => {}), [load])
  useEffect(() => setOpen(false), [month])
  if (!months) return null

  const [year, number] = month.split('-').map(Number) as [number, number]
  const works = worksOf(months, year, number)
  const done = works.filter((w) => w.done.includes(year)).length
  const keep = (saved: Works) => setMonths((all) => [...all!.filter((m) => m.month !== number), saved])
  const change = async (action: () => Promise<Works>) => {
    if (await run(async () => keep(await action()))) setEditing(null)
  }
  return (
    <>
      <div className="month-works">
        {works.length > 0 && (
          <>
            <h3>Prace bez ustalonego dnia <small aria-label={`zrobione ${done} z ${works.length}`}>{done}/{works.length}</small></h3>
            <ul>
              {works.slice(0, open ? undefined : SHOWN).map((work) => {
                const ticked = work.done.includes(year)
                return (
                  <li key={work.id} className={ticked ? 'done' : undefined}>
                    <label><input type="checkbox" checked={ticked} disabled={busy} onChange={() => run(async () => keep(await calls.tickWork(number, { year, id: work.id, done: !ticked })))} /> <span className="name">{work.work}</span></label>
                    <button className="quiet" aria-label={`Zmień: ${work.work}`} onClick={() => setEditing(work)}>Zmień</button>
                  </li>
                )
              })}
            </ul>
          </>
        )}
        {works.length > SHOWN && <button className="quiet" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Mniej' : `Więcej (${works.length - SHOWN})`}</button>}
        <button className="quiet" onClick={() => setEditing('new')}>Dodaj pracę na ten miesiąc</button>
      </div>
      {editing && (
        <Dialog title={editing === 'new' ? `Praca na ${monthTitle(month)}` : 'Zmień pracę miesiąca'} onClose={() => setEditing(null)}>
          <WorkForm
            work={editing === 'new' ? null : editing}
            month={month}
            busy={busy}
            onSave={(work, yearly) => change(() => (editing === 'new' ? calls.addMonthWork(number, { work, year, yearly }) : calls.updateMonthWork(number, editing.id, { work, yearly })))}
            onDelete={(years) => editing !== 'new' && change(() => calls.deleteMonthWork(number, editing.id, years, year))}
          />
        </Dialog>
      )}
    </>
  )
}

function WorkForm({ work, month, busy, onSave, onDelete }: {
  work: MonthWork | null
  month: string
  busy: boolean
  onSave: (work: string, yearly: boolean) => void
  onDelete: (years: 'one' | 'following' | 'all') => void
}) {
  const [text, setText] = useState(work?.work ?? '')
  const [yearly, setYearly] = useState(false)
  const once = work !== null && work.until_year === work.from_year
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (text.trim()) onSave(text.trim(), yearly)
  }
  return (
    <form onSubmit={submit}>
      <Field label="Co jest do zrobienia">
        <input required maxLength={200} placeholder="Np. Usuń z drzew zaschnięte owoce (mumie)" value={text} onChange={(e) => setText(e.target.value)} />
      </Field>
      {(!work || once) && <label className="check"><input type="checkbox" checked={yearly} onChange={(e) => setYearly(e.target.checked)} /> Powtarzaj co roku od {work?.from_year ?? month.slice(0, 4)}</label>}
      {work && !once && <p className="hint">Powtarza się co roku od {work.from_year}{work.until_year && ` do ${work.until_year}`}. Zmiana treści obejmie całą serię.</p>}
      <p className="hint">Taka praca nie ma dnia i nigdy nie jest zaległa.</p>
      <button className="primary" disabled={busy}>Zapisz</button>
      {work && (
        <fieldset className="delete">
          <legend>Usuń</legend>
          {once ? <ConfirmButton disabled={busy} confirm="Na pewno usunąć?" onConfirm={() => onDelete('all')}>Usuń pracę</ConfirmButton> : (
            <div className="buttons">
              <ConfirmButton disabled={busy} confirm={`Usunąć tylko z ${month.slice(0, 4)}?`} onConfirm={() => onDelete('one')}>Tylko ten wpis</ConfirmButton>
              <ConfirmButton disabled={busy} confirm={`Usunąć od ${month.slice(0, 4)}?`} onConfirm={() => onDelete('following')}>Ten i kolejne</ConfirmButton>
              <ConfirmButton disabled={busy} confirm="Usunąć wszystkie lata z historią?" onConfirm={() => onDelete('all')}>Cała seria</ConfirmButton>
            </div>
          )}
        </fieldset>
      )}
    </form>
  )
}
