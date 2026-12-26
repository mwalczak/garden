import { type FormEvent, useState } from 'react'
import type { NewYearlyDate, YearlyDate } from './api'
import { monthTitle } from './dates'
import { useGarden } from './garden'
import { ConfirmButton, Dialog, Field, useAction } from './ui'

const MONTHS = Array.from({ length: 12 }, (_, i) => monthTitle(`2024-${String(i + 1).padStart(2, '0')}`).split(' ')[0]!)
/** In a leap year. */
const daysIn = (month: number) => new Date(2024, month, 0).getDate()

export const newYearlyDate = (day: string): NewYearlyDate =>
  ({ month: Number(day.slice(5, 7)), day: Number(day.slice(8)), name: '', icon: '📅', notes: null })

/** Adds what the calendar reminds of every year, or changes one that has its `id`. */
export function YearlyDateDialog({ date, onClose }: { date: NewYearlyDate | YearlyDate; onClose: () => void }) {
  const { change, calls } = useGarden()
  const { busy, run } = useAction()
  const id = 'id' in date ? date.id : null
  const [{ month, day, name, icon, notes }, setBody] = useState<NewYearlyDate>(date)
  const set = (changed: Partial<NewYearlyDate>) => setBody((b) => ({ ...b, ...changed }))
  /** Puts the saved one in its place in the year; null: it was deleted. */
  const put = (saved: YearlyDate | null) =>
    change((g) => ({
      ...g,
      yearly_dates: [...g.yearly_dates.filter((d) => d.id !== id), ...(saved ? [saved] : [])].sort((a, b) => a.month - b.month || a.day - b.day),
    }))
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    const body = { month, day, name, icon, notes: notes?.trim() || null }
    if (await run(async () => put(await (id ? calls.updateYearlyDate(id, body) : calls.createYearlyDate(body))))) onClose()
  }
  const remove = async () => {
    if (await run(async () => { await calls.deleteYearlyDate(id!); put(null) })) onClose()
  }
  return (
    <Dialog title={id ? 'Coroczna data' : 'Dodaj coroczną datę'} onClose={onClose}>
      <p className="hint">Kalendarz przypomni o niej co roku. To nie jest praca, więc nigdy nie będzie zaległa.</p>
      <form onSubmit={(e) => void submit(e)}>
        <div className="row">
          <Field label="Ikona"><input className="emoji-input" required maxLength={16} value={icon} onChange={(e) => set({ icon: e.target.value })} /></Field>
          <Field label="Nazwa"><input required maxLength={200} value={name} onChange={(e) => set({ name: e.target.value })} /></Field>
        </div>
        <div className="row">
          <Field label="Dzień"><input type="number" required min={1} max={daysIn(month)} value={day || ''} onChange={(e) => set({ day: e.target.valueAsNumber || 0 })} /></Field>
          <Field label="Miesiąc">
            <select value={month} onChange={(e) => set({ month: Number(e.target.value) })}>{MONTHS.map((m, i) => <option key={m} value={i + 1}>{m}</option>)}</select>
          </Field>
        </div>
        <Field label="Notatka"><textarea rows={3} maxLength={4000} value={notes ?? ''} onChange={(e) => set({ notes: e.target.value })} /></Field>
        <button className="primary" disabled={busy}>Zapisz</button>
      </form>
      {id && (
        <div className="dialog-foot">
          <ConfirmButton confirm="Na pewno usunąć ze wszystkich lat?" disabled={busy} onConfirm={() => void remove()}>Usuń</ConfirmButton>
        </div>
      )}
    </Dialog>
  )
}
