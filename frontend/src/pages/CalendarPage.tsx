import { type TouchEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { Bed, Calendar, Garden, GardenEvent, HealthEvent, NewTask, NewYearlyDate, Photo, PhotoLinks, SeasonNote, Task, YearlyDate } from '../api'
import { addDays, addMonths, longDay, monthGrid, monthOf, monthTitle, relativeDay, today, yearBefore, yearlyOn } from '../dates'
import { EVENT_ICON, EventDialog, newEvent, SIGN_ICON } from '../Events'
import { useGarden } from '../garden'
import { about, DIAGNOSES, EVENT_ICONS, eventName, kindOf, plantName, plantOrSpecies } from '../health'
import { count, repeatLabel, TASK_KINDS } from '../labels'
import { LastYear, loadMemories, type Memories } from '../LastYear'
import { MonthWorks } from '../MonthWorks'
import { Photos, useSendPhotos } from '../Photos'
import { NOTE_ICON } from '../SeasonNotes'
import { drawable, moonTimes, type RiseAndSet, skyOf, sunTimes } from '../sky'
import { SkySettings } from '../SkySettings'
import { CropOf, useBeds } from '../Beds'
import { TaskForm } from '../TaskForm'
import { DayWeather } from '../Weather'
import { newYearlyDate, YearlyDateDialog } from '../YearlyDates'
import { ConfirmButton, Dialog, Failed, Loading, useAction } from '../ui'

const WEEKDAYS = ['pon.', 'wt.', 'śr.', 'czw.', 'pt.', 'sob.', 'niedz.']
/** How many days ahead "to do" looks. */
const AHEAD = 14
const SHOWN_PER_DAY = 3

interface Day {
  /** How many photos each task has. */
  photos: Map<string, number>
  plantings: Calendar['plantings']
  tasks: Task[]
  upcoming: Task[]
  health: HealthEvent[]
  events: GardenEvent[]
  /** Taken that day, or of its work and events. */
  pictures: Photo[]
}

export function CalendarPage() {
  const { garden, calls, readOnly } = useGarden()
  const { busy, run } = useAction()
  const sendPhotos = useSendPhotos()
  const now = today()
  const [params] = useSearchParams()
  const asked = params.get('miesiac')
  const first = params.get('dzien') ?? (asked ? firstShown(asked, now) : now)
  const [month, setMonth] = useState(monthOf(first))
  const [day, setDay] = useState(first)
  // It may be opened from far down another page.
  useEffect(() => {
    window.scrollTo(0, 0)
  }, [])
  const [calendar, setCalendar] = useState<Calendar | null>(null)
  /** The first day of the weeks in `calendar`: another month may still be on its way. */
  const [loaded, setLoaded] = useState('')
  const [todo, setTodo] = useState<Calendar | null>(null)
  /** What was overdue until today. */
  const [justDone, setJustDone] = useState<Pick<Calendar, 'tasks' | 'photos'>>({ tasks: [], photos: [] })
  const [memories, setMemories] = useState<Memories | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [form, setForm] = useState<{ task?: Task } | null>(null)
  const [event, setEvent] = useState<{ event: GardenEvent; stored: boolean } | null>(null)
  const [yearly, setYearly] = useState<NewYearlyDate | null>(null)
  const days = useMemo(() => monthGrid(month), [month])

  const [beds] = useBeds()
  const [conclusions, setConclusions] = useState<SeasonNote[]>([])

  const load = useCallback(async () => {
    const [shown, soon, done, learnt] = await Promise.all([
      calls.calendar(days[0]!, days.at(-1)!),
      calls.calendar(now, addDays(now, AHEAD)),
      readOnly ? [] : calls.doneOn(now),
      readOnly ? [] : calls.seasonNotes(),
    ])
    const late = done.filter((t) => t.due_on < now)
    const ofLate = await Promise.all(late.map((t) => calls.photosOfTask(t.id)))
    return () => {
      setCalendar(shown)
      setLoaded(days[0]!)
      setTodo(soon)
      setConclusions(learnt)
      setJustDone({ tasks: late, photos: ofLate.flat() })
      setError(null)
    }
  }, [calls, days, now, readOnly])
  // Only the latest month asked for is shown, however the answers arrive.
  useEffect(() => {
    let current = true
    load().then((show) => current && show(), (e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [load])

  const remember = useCallback(async () => {
    const found = readOnly ? null : await loadMemories(calls, day)
    return () => setMemories(found)
  }, [calls, day, readOnly])
  // The calendar is of use without them, so a failure only leaves them out.
  useEffect(() => {
    let current = true
    remember().then((show) => current && show(), () => {})
    return () => {
      current = false
    }
  }, [remember])

  const act = async (action: () => Promise<unknown>) =>
    run(async () => {
      await action()
      ;(await load())()
      ;(await remember())()
    })
  const toggle = (task: Task) => act(() => (task.done_on ? calls.reopenTask(task.id) : calls.completeTask(task.id, now)))
  const submit = async (body: NewTask, photos: File[], shows: PhotoLinks) => {
    const { kind, due_on, notes, repeat_days } = body
    const done = await act(async () => {
      const { id, done_on } = await (form?.task ? calls.updateTask(form.task.id, { kind, due_on, notes, repeat_days }) : calls.createTask(body))
      await sendPhotos(photos, done_on ?? now, { ...shows, task_id: id })
    })
    if (!done) return
    setForm(null)
    if (form?.task?.due_on !== due_on) show(due_on)
  }
  const { quarter } = skyOf(day, garden)
  const show = (next: string) => {
    setDay(next)
    if (!days.includes(next) || monthOf(next) !== month) setMonth(monthOf(next))
  }
  const swipe = useSwipe((days) => show(addDays(day, days)))
  const turn = (months: number) => {
    const next = addMonths(month, months)
    setMonth(next)
    setDay(firstShown(next, now))
  }

  if (error && !calendar) return <Failed message={error} retry={() => load().then((s) => s(), (e: Error) => setError(e.message))} />
  if (!calendar || !todo) return <Loading />

  const byDay = group(calendar)
  const chosen = byDay.get(day)
  // What was overdue until today stays in its place, ticked off.
  const late = [...todo.overdue, ...justDone.tasks].sort((a, b) => a.due_on.localeCompare(b.due_on) || a.id.localeCompare(b.id))
  const work = [...late, ...todo.tasks]
  const photos = [...new Map([calendar, todo, justDone, memories].flatMap((from) => from?.photos ?? []).map((p) => [p.id, p])).values()]
  const photosOf = (task: Task) => photos.filter((p) => p.task_id === task.id)
  const pictures = chosen?.pictures.filter((p) => !chosen.events.some((e) => e.id === p.event_id)) ?? []
  const caption = (p: Photo) => {
    const task = calendar.tasks.find((t) => t.id === p.task_id)
    return p.notes ?? (task && !p.species_id ? kindOf(task).label : plantOrSpecies(garden, p))
  }
  const row = (task: Task) => (
    <TaskRow key={task.id} task={task} beds={beds} photos={photosOf(task).length} garden={garden} now={now} busy={busy} readOnly={readOnly} onToggle={() => toggle(task)} onEdit={() => setForm({ task })} />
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
        {!readOnly && <MonthWorks month={month} />}
        <div className="weekdays" aria-hidden="true">{WEEKDAYS.map((d) => <span key={d}>{d}</span>)}</div>
        <div className="days">
          {days.map((d) => (
            <DayCell key={d} day={d} content={byDay.get(d)} garden={garden} now={now} outside={monthOf(d) !== month} chosen={d === day} onChoose={() => setDay(d)} />
          ))}
        </div>
      </section>

      <aside>
        <section {...swipe}>
          <header className="day-head">
            <button aria-label="Poprzedni dzień" onClick={() => show(addDays(day, -1))}>‹</button>
            <h2 aria-live="polite">{longDay(day)}{day.slice(0, 4) !== now.slice(0, 4) && ` ${day.slice(0, 4)}`} <span role="img" aria-label={quarter.name} title={`${quarter.name}. ${quarter.about}`}>{drawable(quarter.icon)}</span></h2>
            <button aria-label="Następny dzień" onClick={() => show(addDays(day, 1))}>›</button>
          </header>
          <DaySky day={day} />
          {!chosen && <p className="hint">{loaded === days[0] ? 'Nic na ten dzień.' : 'Wczytuję…'}</p>}
          {chosen && (
            <ul className="entries">
              {chosen.tasks.map(row)}
              {chosen.upcoming.map((t) => (
                <li key={t.id} className="entry later">
                  <span className="entry-icon">{TASK_KINDS[t.kind].icon}</span>
                  <span>{TASK_KINDS[t.kind].label}<small>{about(t, garden)}, powtórzy się {repeatLabel(t.repeat_days!)}</small></span>
                </li>
              ))}
              {chosen.events.map((e) => (
                <li key={e.id} className="entry">
                  <span className="entry-icon">{e.first_sign ? SIGN_ICON : EVENT_ICON}</span>
                  <span>
                    {e.name}
                    {e.first_sign && <small>Pierwsza oznaka sezonu. <Link to="../sezony" relative="path">Porównaj lata</Link></small>}
                    {e.species_id && <small>{plantOrSpecies(garden, e)}</small>}
                    {e.notes && <small className="note">{e.notes}</small>}
                    <CropOf beds={beds} id={e.id} />
                    {conclusions.filter((n) => n.event_id === e.id).map((n) => <small key={n.id} className="note">{NOTE_ICON} Na przyszły sezon: {n.text}</small>)}
                    <Photos photos={photos.filter((p) => p.event_id === e.id)} busy={busy} act={act} caption={(p) => (p.notes !== e.notes && p.notes) || ''} />
                  </span>
                  <button className="quiet" onClick={() => setEvent({ event: e, stored: true })}>Zmień</button>
                </li>
              ))}
              {chosen.health.map((e, i) => (
                <li key={i} className="entry">
                  <span className="entry-icon">{EVENT_ICONS[e.kind]}</span>
                  <span>
                    {eventName(e)}
                    <small>{plantName(garden, e.plant_id, e.species_id)}{e.kind === 'noticed' && e.problem && `, ${DIAGNOSES[e.diagnosis!].toLocaleLowerCase('pl')}`}</small>
                  </span>
                  <Link to={`../zdrowie?${e.occurrence_id ? `wystapienie=${e.occurrence_id}` : `roslina=${e.plant_id ?? ''}`}`} relative="path">Historia</Link>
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
          {!readOnly && <p><button className="quiet add-event" onClick={() => setEvent({ event: newEvent(day), stored: false })}>Dodaj wydarzenie</button> <button className="quiet add-event" onClick={() => setYearly(newYearlyDate(day))}>Dodaj coroczną datę</button></p>}
          {pictures.length > 0 && (
            <div>
              <h3>Zdjęcia</h3>
              <Photos photos={pictures} busy={busy} act={act} caption={caption} />
            </div>
          )}
          {memories?.day === yearBefore(day) && <LastYear key={day} memories={memories} onOpen={(entry) => ('task' in entry ? setForm(entry) : setEvent({ event: entry.event, stored: true }))} />}
        </section>
        <section>
          <h2>Do zrobienia</h2>
          {work.length === 0 ? (
            <p className="hint">Nic zaległego ani na najbliższe dwa tygodnie.</p>
          ) : (
            <ul className="entries">{work.map(row)}</ul>
          )}
        </section>
      </aside>

      {form && (
        <Dialog title={form.task ? 'Zmień pracę' : 'Dodaj pracę'} onClose={() => setForm(null)}>
          {form.task && <Photos photos={photosOf(form.task)} busy={busy} act={act} />}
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
      {yearly && <YearlyDateDialog date={yearly} onClose={() => setYearly(null)} />}
      {event && (
        <EventDialog
          {...event}
          onClose={() => setEvent(null)}
          onChanged={async (saved) => {
            ;(await load())()
            ;(await remember())()
            if (saved && saved !== event.event.day) show(saved)
          }}
        />
      )}
    </main>
  )
}

/** The day to show in a month at first. */
const firstShown = (month: string, now: string) => (month === monthOf(now) ? now : `${month}-01`)

/** Touch handlers for a finger moved sideways: to the left gives 1, to the right -1. */
function useSwipe(onSwipe: (step: 1 | -1) => void) {
  const start = useRef<{ x: number; y: number } | null>(null)
  return {
    onTouchStart: ({ touches }: TouchEvent) => {
      start.current = touches.length === 1 ? { x: touches[0]!.clientX, y: touches[0]!.clientY } : null
    },
    onTouchEnd: ({ changedTouches }: TouchEvent) => {
      if (!start.current) return
      const x = changedTouches[0]!.clientX - start.current.x
      const y = changedTouches[0]!.clientY - start.current.y
      start.current = null
      if (Math.abs(x) > 50 && Math.abs(x) > 2 * Math.abs(y)) onSwipe(x < 0 ? 1 : -1)
    },
  }
}

function group(calendar: Calendar): Map<string, Day> {
  const photos = new Map<string, number>()
  for (const { task_id } of calendar.photos) if (task_id) photos.set(task_id, (photos.get(task_id) ?? 0) + 1)
  const days = new Map<string, Day>()
  const at = (date: string) => {
    let day = days.get(date)
    if (!day) days.set(date, (day = { photos, plantings: [], tasks: [], upcoming: [], health: [], events: [], pictures: [] }))
    return day
  }
  for (const p of calendar.plantings) at(p.date).plantings.push(p)
  for (const t of calendar.tasks) at(t.due_on).tasks.push(t)
  for (const e of calendar.health) at(e.date).health.push(e)
  for (const e of calendar.events) at(e.day).events.push(e)
  const entries = new Map([...calendar.tasks.map((t) => [t.id, t.due_on] as const), ...calendar.events.map((e) => [e.id, e.day] as const)])
  for (const p of calendar.photos) {
    for (const date of new Set([p.taken_on, entries.get(p.task_id ?? p.event_id ?? '')])) if (date) at(date).pictures.push(p)
  }
  const open = new Map([...calendar.overdue, ...calendar.tasks].map((t) => [t.id, t]))
  for (const u of calendar.upcoming) at(u.date).upcoming.push(open.get(u.task_id)!)
  return days
}

/** What the sky and tradition say about the chosen day. */
function DaySky({ day }: { day: string }) {
  const { garden, readOnly } = useGarden()
  const [choosing, setChoosing] = useState(false)
  const [yearly, setYearly] = useState<YearlyDate | null>(null)
  const { location } = garden
  const { phase, rest } = skyOf(day, garden)
  return (
    <div className="sky">
      <p>{phase.main?.icon} {phase.name}{phase.main?.time && `, ${phase.main.time}`}</p>
      {rest && <p className="rest">{garden.moon_advice.rest_day}</p>}
      {location && (
        <p className="times">
          <RiseSet icon="☀️" name="Słońce" times={sunTimes(day, location)} />
          <RiseSet icon="🌙" name="Księżyc" times={moonTimes(day, location)} />
          {!readOnly && <button className="quiet" onClick={() => setChoosing(true)}>{location.place}</button>}
        </p>
      )}
      {location && !readOnly && day < today() && <DayWeather day={day} />}
      {!location && !readOnly && (
        <p><button className="quiet" onClick={() => setChoosing(true)}>Wybierz miejscowość, żeby widzieć wschody, zachody i pogodę</button></p>
      )}
      {yearlyOn(garden.yearly_dates, day).map((d) => (
        <div key={d.id} className="yearly">
          <span className="entry-icon" aria-hidden="true">{d.icon}</span>
          <span><strong>{d.name}</strong>{d.notes && <small>{d.notes}</small>}</span>
          {!readOnly && <button className="quiet" onClick={() => setYearly(d)}>Zmień</button>}
        </div>
      ))}
      {yearly && <YearlyDateDialog date={yearly} onClose={() => setYearly(null)} />}
      {choosing && (
        <Dialog title="Słońce i Księżyc" onClose={() => setChoosing(false)}>
          <SkySettings />
        </Dialog>
      )}
    </div>
  )
}

function RiseSet({ icon, name, times }: { icon: string; name: string; times: RiseAndSet }) {
  return (
    <span role="img" aria-label={`${name}: wschód ${times.rise ?? 'brak'}, zachód ${times.set ?? 'brak'}`}>
      {icon} ↑ {times.rise ?? '–'} ↓ {times.set ?? '–'}
    </span>
  )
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
  const items: { key: string; className: string; icon: string; text: string; photos?: number }[] = []
  for (const t of content?.tasks ?? []) {
    const state = t.done_on ? 'done' : t.due_on < now ? 'late' : 'open'
    items.push({ key: t.id, className: state, icon: kindOf(t).icon, text: kindOf(t).label, photos: content?.photos.get(t.id) })
  }
  content?.health.forEach((e, i) => items.push({ key: `health-${i}`, className: 'health', icon: EVENT_ICONS[e.kind], text: eventName(e) }))
  for (const t of content?.upcoming ?? []) {
    items.push({ key: `${t.id}-next`, className: 'later', icon: TASK_KINDS[t.kind].icon, text: TASK_KINDS[t.kind].label })
  }
  for (const p of content?.plantings ?? []) {
    const species = garden.species.find((s) => s.id === p.species_id)
    const times = p.plant_ids.length > 1 ? ` × ${p.plant_ids.length}` : ''
    items.push({ key: p.species_id, className: 'planted', icon: species?.emoji ?? '🌱', text: `${species?.name ?? ''}${times}` })
  }
  for (const e of content?.events ?? []) items.push({ key: e.id, className: 'event', icon: e.first_sign ? SIGN_ICON : EVENT_ICON, text: e.name })
  const pictured = (content?.pictures.length ?? 0) > 0
  const hidden = items.length - SHOWN_PER_DAY
  const { location, rest_phases, moon_advice } = garden
  const { phase, rest, quarter } = useMemo(() => skyOf(day, { location, rest_phases, moon_advice }), [day, location, rest_phases, moon_advice])
  const yearly = yearlyOn(garden.yearly_dates, day)
  const classes = ['day', outside && 'outside', day === now && 'today', pictured && 'pictured']
  return (
    <button
      className={classes.filter(Boolean).join(' ')}
      aria-pressed={chosen}
      aria-label={[longDay(day), quarter.name, ...yearly.map((d) => d.name), phase.name, rest && 'dzień odpoczynku', count(items.length, 'wpis', 'wpisy', 'wpisów'), pictured && 'są zdjęcia'].filter(Boolean).join(', ')}
      onClick={onChoose}
    >
      <span className="date">
        <span className="number">{Number(day.slice(8))}</span>
        <span className="sign" title={quarter.name}>{drawable(quarter.icon)}</span>
        {yearly.map((d) => <span key={d.id} className="sign" title={d.name}>{d.icon}</span>)}
      </span>
      {phase.main && (
        <span className={rest ? 'phase rest' : 'phase'} title={rest ? moon_advice.rest_day : phase.name}>
          {phase.main.icon} <span className="phase-name">{phase.main.short}</span> {phase.main.time}
        </span>
      )}
      {items.slice(0, SHOWN_PER_DAY).map((i) => (
        <span key={i.key} className={`chip ${i.className}`}><span>{i.icon}</span><PhotoCount count={i.photos ?? 0} /> <span className="chip-text">{i.text}</span></span>
      ))}
      {hidden > 0 && <span className="more">+{hidden}</span>}
    </button>
  )
}

function PhotoCount({ count: n }: { count: number }) {
  return n > 0 && <span className="photo-count" role="img" aria-label={count(n, 'zdjęcie', 'zdjęcia', 'zdjęć')}> 📷 {n}</span>
}

function TaskRow({ task, beds, photos, garden, now, busy, readOnly, onToggle, onEdit }: {
  task: Task
  beds: Bed[]
  /** How many it has. */
  photos: number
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
  const { label, icon } = kindOf(task)
  return (
    <li className={`entry${task.done_on ? ' done' : ''}${late ? ' late' : ''}`}>
      <input type="checkbox" aria-label={`${label}: zrobione`} checked={task.done_on !== null} disabled={busy || readOnly} onChange={onToggle} />
      <span>
        <span className="name">{icon} {label}</span><PhotoCount count={photos} />
        <small>{details.filter(Boolean).join(', ')}</small>
        {task.notes && <small className="note">{task.notes}</small>}
        <CropOf beds={beds} id={task.id} />
        {!readOnly && !task.done_on && label === 'Kontrola' && <small><Link to={`../zdrowie?zadanie=${task.id}`} relative="path">Zapisz wynik kontroli</Link></small>}
      </span>
      {!readOnly && <button className="quiet" onClick={onEdit}>Zmień</button>}
    </li>
  )
}
