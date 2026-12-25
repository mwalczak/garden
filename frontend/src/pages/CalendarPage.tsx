import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router'
import type { Calendar, Garden, NewTask, Task } from '../api'
import { addDays, addMonths, longDay, monthGrid, monthOf, monthTitle, relativeDay, today } from '../dates'
import { useGarden } from '../garden'
import { count, repeatLabel, TASK_KINDS } from '../labels'
import { daySigns, drawable } from '../moon'
import { TaskForm } from '../TaskForm'
import { ConfirmButton, Dialog, Failed, Loading, useAction } from '../ui'

const WEEKDAYS = ['pon.', 'wt.', 'śr.', 'czw.', 'pt.', 'sob.', 'niedz.']
/** How many days ahead "to do" looks. */
const AHEAD = 14
const SHOWN_PER_DAY = 3

interface Day {
  plantings: Calendar['plantings']
  tasks: Task[]
  upcoming: Task[]
}

export function CalendarPage() {
  const { garden, calls, readOnly } = useGarden()
  const { busy, run } = useAction()
  const now = today()
  const [month, setMonth] = useState(monthOf(now))
  const [day, setDay] = useState(now)
  const [calendar, setCalendar] = useState<Calendar | null>(null)
  const [todo, setTodo] = useState<Calendar | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [form, setForm] = useState<{ task?: Task } | null>(null)
  const days = useMemo(() => monthGrid(month), [month])

  const load = useCallback(async () => {
    const [shown, soon] = await Promise.all([
      calls.calendar(days[0]!, days.at(-1)!),
      calls.calendar(now, addDays(now, AHEAD)),
    ])
    return () => {
      setCalendar(shown)
      setTodo(soon)
      setError(null)
    }
  }, [calls, days, now])
  // Only the latest month asked for is shown, however the answers arrive.
  useEffect(() => {
    let current = true
    load().then((show) => current && show(), (e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [load])

  const act = async (action: () => Promise<unknown>) =>
    run(async () => {
      await action()
      ;(await load())()
    })
  const toggle = (task: Task) => act(() => (task.done_on ? calls.reopenTask(task.id) : calls.completeTask(task.id, now)))
  const submit = async (body: NewTask) => {
    const { kind, due_on, notes, repeat_days } = body
    const done = await act(() =>
      form?.task ? calls.updateTask(form.task.id, { kind, due_on, notes, repeat_days }) : calls.createTask(body))
    if (!done) return
    setForm(null)
    show(due_on)
  }
  const show = (next: string) => {
    setDay(next)
    if (!days.includes(next) || monthOf(next) !== month) setMonth(monthOf(next))
  }
  const turn = (months: number) => {
    const next = addMonths(month, months)
    setMonth(next)
    setDay(next === monthOf(now) ? now : `${next}-01`)
  }

  if (error && !calendar) return <Failed message={error} retry={() => load().then((s) => s(), (e: Error) => setError(e.message))} />
  if (!calendar || !todo) return <Loading />

  const byDay = group(calendar)
  const chosen = byDay.get(day)
  const open = [...todo.overdue, ...todo.tasks.filter((t) => !t.done_on)]
  const row = (task: Task) => (
    <TaskRow key={task.id} task={task} garden={garden} now={now} busy={busy} readOnly={readOnly} onToggle={() => toggle(task)} onEdit={() => setForm({ task })} />
  )
  return (
    <main className="calendar-page">
      <section className="month">
        <header>
          <h2>{monthTitle(month)}</h2>
          <div className="buttons">
            <button aria-label="Poprzedni miesiąc" onClick={() => turn(-1)}>‹</button>
            <button onClick={() => show(now)}>Dzisiaj</button>
            <button aria-label="Następny miesiąc" onClick={() => turn(1)}>›</button>
            {!readOnly && <button className="primary" onClick={() => setForm({})}>Dodaj pracę</button>}
          </div>
        </header>
        <div className="weekdays" aria-hidden="true">{WEEKDAYS.map((d) => <span key={d}>{d}</span>)}</div>
        <div className="days">
          {days.map((d) => (
            <DayCell key={d} day={d} content={byDay.get(d)} garden={garden} now={now} outside={monthOf(d) !== month} chosen={d === day} onChoose={() => setDay(d)} />
          ))}
        </div>
      </section>

      <aside>
        <section>
          <h2>{longDay(day)}</h2>
          <ul className="signs">
            {daySigns(day).map((s) => (
              <li key={s.name}>
                <span className="entry-icon" aria-hidden="true">{drawable(s.icon)}</span>
                <span><strong>{s.name}</strong><small>{s.about}</small></span>
              </li>
            ))}
          </ul>
          {!chosen && <p className="hint">Nic na ten dzień.</p>}
          {chosen && (
            <ul className="entries">
              {chosen.tasks.map(row)}
              {chosen.upcoming.map((t) => (
                <li key={t.id} className="entry later">
                  <span className="entry-icon">{TASK_KINDS[t.kind].icon}</span>
                  <span>{TASK_KINDS[t.kind].label}<small>{about(t, garden)}, powtórzy się {repeatLabel(t.repeat_days!)}</small></span>
                </li>
              ))}
              {chosen.plantings.map((p) => {
                const species = garden.species.find((s) => s.id === p.species_id)
                return (
                  <li key={p.species_id} className="entry">
                    <span className="entry-icon">{species?.emoji}</span>
                    <span>
                      Posadzono: {species?.name}
                      <small>{count(p.plant_ids.length, 'sztuka', 'sztuki', 'sztuk')}</small>
                    </span>
                    <Link to={`..?gatunek=${p.species_id}`} relative="path">Na planie</Link>
                  </li>
                )
              })}
            </ul>
          )}
        </section>
        <section>
          <h2>Do zrobienia</h2>
          {open.length === 0 ? (
            <p className="hint">Nic zaległego ani na najbliższe dwa tygodnie.</p>
          ) : (
            <ul className="entries">{open.map(row)}</ul>
          )}
        </section>
      </aside>

      {form && (
        <Dialog title={form.task ? 'Zmień pracę' : 'Dodaj pracę'} onClose={() => setForm(null)}>
          <TaskForm garden={garden} initial={form.task ?? { due_on: day }} editing={!!form.task} busy={busy} onSubmit={submit} />
          {form.task && (
            <div className="dialog-foot">
              <ConfirmButton
                confirm="Na pewno usunąć?"
                disabled={busy}
                onConfirm={async () => (await act(() => calls.deleteTask(form.task!.id))) && setForm(null)}
              >
                {form.task.repeat_days && !form.task.done_on ? 'Usuń z powtórzeniami' : 'Usuń'}
              </ConfirmButton>
            </div>
          )}
        </Dialog>
      )}
    </main>
  )
}

function group(calendar: Calendar): Map<string, Day> {
  const days = new Map<string, Day>()
  const at = (date: string) => {
    let day = days.get(date)
    if (!day) days.set(date, (day = { plantings: [], tasks: [], upcoming: [] }))
    return day
  }
  for (const p of calendar.plantings) at(p.date).plantings.push(p)
  for (const t of calendar.tasks) at(t.done_on ?? t.due_on).tasks.push(t)
  const open = new Map([...calendar.overdue, ...calendar.tasks].map((t) => [t.id, t]))
  for (const u of calendar.upcoming) at(u.date).upcoming.push(open.get(u.task_id)!)
  return days
}

/** What a task concerns, e.g. "🪻 Lawenda, wszystkie". */
function about(task: Task, garden: Garden): string {
  const name = (id: string | undefined) => {
    const species = garden.species.find((s) => s.id === id)
    return species ? `${species.emoji} ${species.name}` : ''
  }
  if (task.plant_id) return name(garden.plants.find((p) => p.id === task.plant_id)?.species_id)
  if (task.species_id) return `${name(task.species_id)}, wszystkie`
  if (task.area_id) return garden.areas.find((a) => a.id === task.area_id)?.name ?? ''
  return 'Cały ogród'
}

function DayCell({ day, content, garden, now, outside, chosen, onChoose }: {
  day: string
  content: Day | undefined
  garden: Garden
  now: string
  outside: boolean
  chosen: boolean
  onChoose: () => void
}) {
  const items: { key: string; className: string; icon: string; text: string }[] = []
  for (const t of content?.tasks ?? []) {
    const state = t.done_on ? 'done' : t.due_on < now ? 'late' : 'open'
    items.push({ key: t.id, className: state, icon: TASK_KINDS[t.kind].icon, text: TASK_KINDS[t.kind].label })
  }
  for (const t of content?.upcoming ?? []) {
    items.push({ key: `${t.id}-next`, className: 'later', icon: TASK_KINDS[t.kind].icon, text: TASK_KINDS[t.kind].label })
  }
  for (const p of content?.plantings ?? []) {
    const species = garden.species.find((s) => s.id === p.species_id)
    const times = p.plant_ids.length > 1 ? ` × ${p.plant_ids.length}` : ''
    items.push({ key: p.species_id, className: 'planted', icon: species?.emoji ?? '🌱', text: `${species?.name ?? ''}${times}` })
  }
  const hidden = items.length - SHOWN_PER_DAY
  const signs = daySigns(day)
  const classes = ['day', outside && 'outside', day === now && 'today']
  return (
    <button
      className={classes.filter(Boolean).join(' ')}
      aria-pressed={chosen}
      aria-label={[longDay(day), ...signs.map((s) => s.name), count(items.length, 'wpis', 'wpisy', 'wpisów')].join(', ')}
      onClick={onChoose}
    >
      <span className="date">
        <span className="number">{Number(day.slice(8))}</span>
        {signs.map((s) => <span key={s.name} className="sign" title={s.name}>{drawable(s.icon)}</span>)}
      </span>
      {items.slice(0, SHOWN_PER_DAY).map((i) => (
        <span key={i.key} className={`chip ${i.className}`}><span>{i.icon}</span> <span className="chip-text">{i.text}</span></span>
      ))}
      {hidden > 0 && <span className="more">+{hidden}</span>}
    </button>
  )
}

function TaskRow({ task, garden, now, busy, readOnly, onToggle, onEdit }: {
  task: Task
  garden: Garden
  now: string
  busy: boolean
  readOnly: boolean
  onToggle: () => void
  onEdit: () => void
}) {
  const late = !task.done_on && task.due_on < now
  const when = task.done_on ? `zrobione ${relativeDay(task.done_on, now)}` : `${late ? 'zaległe od: ' : ''}${relativeDay(task.due_on, now)}`
  const details = [about(task, garden), when, task.repeat_days && repeatLabel(task.repeat_days)]
  const label = TASK_KINDS[task.kind].label
  return (
    <li className={`entry${task.done_on ? ' done' : ''}${late ? ' late' : ''}`}>
      <input type="checkbox" aria-label={`${label}: zrobione`} checked={task.done_on !== null} disabled={busy || readOnly} onChange={onToggle} />
      <span>
        {TASK_KINDS[task.kind].icon} {label}
        <small>{details.filter(Boolean).join(', ')}</small>
        {task.notes && <small className="note">{task.notes}</small>}
      </span>
      {!readOnly && <button className="quiet" onClick={onEdit}>Zmień</button>}
    </li>
  )
}
