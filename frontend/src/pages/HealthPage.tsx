import { type ReactNode, useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { Check, Forecast, Health, NewOccurrence, NewProblem, Occurrence, PhotoLinks, Problem, Product, Task, Treatment } from '../api'
import { fullDay, relativeDay, today } from '../dates'
import { useGarden } from '../garden'
import {
  amountOf, CATEGORIES, CHECK_ICON, DIAGNOSES, EFFECTS, EVENT_ICONS, history, type HistoryRecord, isAvailable, isExpired, noticed, placeOfHealth, placeOfProblem, plantName, PROBLEM_ICONS, PROBLEM_KINDS, problemIcon, problemName, RESULTS, SEVERITIES,
  STATUSES, steps, summary, treatmentName, UNKNOWN_PROBLEM,
} from '../health'
import { CheckForm, OccurrenceForm, ProblemForm, ProductForm, ReminderForm, TreatmentForm } from '../HealthForms'
import { count, keys } from '../labels'
import { PhotoPicker, Photos, useSendPhotos } from '../Photos'
import { ConfirmButton, Dialog, Failed, Field, Loading, useAction } from '../ui'

const TABS = [['', 'Historia'], ['srodki', 'Moje środki'], ['problemy', 'Szkodniki i choroby']] as const

/** What the parts of the page share. */
interface Shared {
  health: Health
  busy: boolean
  /** Does something and loads everything again; false when it failed. */
  act: (action: () => Promise<unknown>) => Promise<boolean>
  /** Sends photos of something just saved, or already on the page. */
  send: (files: File[], day: string, shows: PhotoLinks) => Promise<void>
}

/** Pests and diseases of the garden's plants, and what was done about them. */
export function HealthPage() {
  const { calls, garden } = useGarden()
  const { busy, run } = useAction()
  const [params, setParams] = useSearchParams()
  const send = useSendPhotos()
  const [health, setHealth] = useState<Health | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [adding, setAdding] = useState<Partial<NewOccurrence> | null>(null)
  const load = useCallback(async () => {
    setHealth(await calls.health())
    setError(null)
  }, [calls])
  const reload = useCallback(() => load().catch((e: Error) => setError(e.message)), [load])
  useEffect(() => void reload(), [reload])

  if (error && !health) return <Failed message={error} retry={reload} />
  if (!health) return <Loading />

  const act: Shared['act'] = async (action) => {
    const done = await run(action)
    // Also after a failure: a part of it may have been saved.
    await reload()
    return done
  }
  const shared: Shared = { health, busy, act, send }
  const go = (next: Record<string, string>) => setParams(next)
  const tab = params.get('widok') ?? ''
  const occurrence = health.occurrences.find((o) => o.id === params.get('wystapienie'))
  const reminder = health.reminders.find((t) => t.id === params.get('zadanie'))
  const newFor = params.get('nowe')
  const form = adding ?? (newFor ? { plant_id: newFor } : null)
  const closeForm = () => {
    setAdding(null)
    if (newFor) go({ roslina: newFor })
  }

  const saveOccurrence = async (body: NewOccurrence, problem: NewProblem | null, photos: File[]) => {
    let saved: Occurrence | undefined
    const done = await act(async () => {
      saved = await calls.createOccurrence({ ...body, problem_id: await problemId(calls, health, body, problem) })
      await send(photos, body.noticed_on, { occurrence_id: saved.id })
    })
    if (!done || !saved) return
    setAdding(null)
    go({ wystapienie: saved.id })
  }
  const answer = async (task: Task, body: Parameters<Parameters<typeof CheckForm>[0]['onSubmit']>[0], photos: File[]) => {
    const about = task.occurrence_id ? { occurrence_id: task.occurrence_id } : { plant_id: task.plant_id, problem_id: task.problem_id }
    const done = await act(async () => {
      const check = await calls.createCheck({ ...about, ...body, task_id: task.id })
      await send(photos, body.checked_on, { check_id: check.id })
    })
    if (!done) return
    go(task.occurrence_id ? { wystapienie: task.occurrence_id } : { roslina: task.plant_id ?? '' })
    if (body.result === 'symptoms' && task.plant_id) {
      setAdding({ plant_id: task.plant_id, problem_id: task.problem_id ?? null, diagnosis: 'suspected', noticed_on: body.checked_on, severity: body.severity })
    }
  }
  return (
    <main className="page health">
      {occurrence ? (
        <OccurrenceDetails key={occurrence.id} {...shared} occurrence={occurrence} />
      ) : (
        <>
          <div className="buttons" role="group" aria-label="Widok">
            {TABS.map(([id, label]) => (
              <button key={id} aria-pressed={id === tab} onClick={() => go(id ? { widok: id } : {})}>{label}</button>
            ))}
          </div>
          {tab === 'srodki' ? <Products {...shared} /> : tab === 'problemy' ? <Problems {...shared} /> : (
            <History {...shared} onAdd={() => setAdding({ plant_id: params.get('roslina') ?? '' })} />
          )}
        </>
      )}
      {form && (
        <Dialog title="Szkodnik lub choroba" onClose={closeForm}>
          <OccurrenceForm garden={garden} health={health} initial={form} busy={busy} onSubmit={saveOccurrence} />
        </Dialog>
      )}
      {reminder && !form && (
        <Dialog title={`Kontrola: ${reminderName(health, reminder)}`} onClose={() => go(reminder.occurrence_id ? { wystapienie: reminder.occurrence_id } : {})}>
          <CheckForm preventive={!reminder.occurrence_id} busy={busy} onSubmit={(body, photos) => void answer(reminder, body, photos)} />
        </Dialog>
      )}
    </main>
  )
}

/** The problem of a form, added to the list when it is new. */
async function problemId(calls: ReturnType<typeof useGarden>['calls'], health: Health, body: NewOccurrence, problem: NewProblem | null) {
  if (!problem) return body.problem_id
  const same = health.problems.find((p) => p.name.toLocaleLowerCase('pl') === problem.name.toLocaleLowerCase('pl'))
  return (same ?? await calls.createProblem(problem)).id
}

const reminderName = (health: Health, task: Task) =>
  problemName(health, task.problem_id ?? health.occurrences.find((o) => o.id === task.occurrence_id)?.problem_id ?? null)

function History({ health, busy, act, onAdd }: Shared & { onAdd: () => void }) {
  const { garden, calls } = useGarden()
  const [params, setParams] = useSearchParams()
  const [plant, problem, product, year] = ['roslina', 'problem', 'srodek', 'rok'].map((name) => params.get(name))
  const records = history(health, { plant, problem, product, year })
  const all = [...health.occurrences, ...health.preventive_checks, ...health.uses]
  const years = [...new Set(history(health, {}).map((r) => r.date.slice(0, 4)).filter(Boolean))].sort().reverse()
  const plants = [...new Set([...all.map((r) => r.plant_id), plant ?? null])].filter((id) => id !== null)
  const filter = (name: string, label: string, everything: string, options: [string, string][]) => (
    <Field label={label}>
      <select
        value={params.get(name) ?? ''}
        onChange={(e) => {
          const next = new URLSearchParams(params)
          if (e.target.value) next.set(name, e.target.value)
          else next.delete(name)
          setParams(next, { replace: true })
        }}
      >
        <option value="">{everything}</option>
        {options.map(([id, text]) => <option key={id} value={id}>{text}</option>)}
      </select>
    </Field>
  )
  const forecasts = health.forecasts.filter((f) => (!plant || f.plant_id === plant) && (!problem || f.problem_id === problem))
  return (
    <>
      {forecasts.length > 0 && (
        <section className="card forecasts">
          <h2>Warto sprawdzić wcześniej</h2>
          <p className="hint">Ten sam problem pojawił się na tej samej roślinie o podobnej porze dwa sezony z rzędu. To tylko obejrzenie rośliny, bez oprysku na zapas.</p>
          <ul>
            {forecasts.map((f) => (
              <ForecastRow
                key={`${f.plant_id} ${f.problem_id} ${f.season}`}
                forecast={f}
                health={health}
                busy={busy}
                onAccept={(day) => void act(() => calls.acceptForecast({ plant_id: f.plant_id, problem_id: f.problem_id, season: f.season, check_on: day }))}
                onReject={() => void act(() => calls.rejectForecast({ plant_id: f.plant_id, problem_id: f.problem_id, season: f.season }))}
              />
            ))}
          </ul>
        </section>
      )}
      {health.reminders.length > 0 && (
        <section>
          <h2>Zaplanowane kontrole</h2>
          <ul className="entries">
            {health.reminders.map((t) => (
              <li key={t.id} className="entry">
                <span className="entry-icon">{CHECK_ICON}</span>
                <span>{reminderName(health, t)}<small>{plantName(garden, t.plant_id)}, {relativeDay(t.due_on)}</small></span>
                <Link to={`?zadanie=${t.id}`}>Zapisz wynik</Link>
              </li>
            ))}
          </ul>
        </section>
      )}
      <section>
        <header className="section-head">
          <h2>Historia</h2>
          <button className="primary" disabled={garden.plants.length === 0} onClick={onAdd}>Dodaj szkodnika lub chorobę</button>
        </header>
        {all.length > 0 && (
          <div className="filters">
            {filter('roslina', 'Roślina', 'wszystkie', plants.map((id) => [id, plantName(garden, id)]))}
            {filter('problem', 'Problem', 'wszystkie', health.problems.map((p) => [p.id, p.name]))}
            {filter('srodek', 'Użyty środek', 'dowolny', health.products.map((p) => [p.id, p.name]))}
            {filter('rok', 'Sezon', 'wszystkie', years.map((y) => [y, y]))}
          </div>
        )}
        {records.length === 0 && (
          <p className="hint">
            {all.length === 0 || plant
              ? 'Nic tu jeszcze nie ma. Zapisz, gdy zauważysz na roślinie szkodnika lub chorobę, żeby za rok wiedzieć, co pomogło.'
              : 'Nic nie pasuje do wybranych filtrów.'}
          </p>
        )}
        {bySeason(records).map(([season, inSeason]) => (
          <section key={season} className="season">
            <h3>{season || 'Data nieznana'}</h3>
            <ul className="entries">
              {inSeason.map((r) => (r.occurrence
                ? <OccurrenceRow key={r.occurrence.id} occurrence={r.occurrence} health={health} />
                : 'use' in r ? <UseRow key={r.use.id} use={r.use} health={health} busy={busy} act={act} />
                : <PreventiveRow key={r.check.id} check={r.check} health={health} busy={busy} act={act} />))}
            </ul>
          </section>
        ))}
      </section>
    </>
  )
}

function bySeason(records: HistoryRecord[]): [string, HistoryRecord[]][] {
  const seasons = new Map<string, HistoryRecord[]>()
  for (const r of records) {
    const year = r.date.slice(0, 4)
    seasons.set(year, [...(seasons.get(year) ?? []), r])
  }
  return [...seasons]
}

function ForecastRow({ forecast, health, busy, onAccept, onReject }: {
  forecast: Forecast
  health: Health
  busy: boolean
  onAccept: (day: string) => void
  onReject: () => void
}) {
  const { garden } = useGarden()
  const [day, setDay] = useState(forecast.check_on)
  return (
    <li>
      <p>
        <strong>{problemName(health, forecast.problem_id)}</strong>, {plantName(garden, forecast.plant_id)}
        <small>
          Zauważone wcześniej: {forecast.based_on.map((o) => fullDay(o.noticed_on)).join(', ')}.{' '}
          <Link to={`?roslina=${forecast.plant_id}&problem=${forecast.problem_id}`}>Historia rośliny</Link>
        </small>
      </p>
      <div className="row">
        <Field label="Dzień kontroli">
          <input type="date" min={today()} value={day} onChange={(e) => setDay(e.target.value)} />
        </Field>
        <button className="primary" disabled={busy || !day} onClick={() => onAccept(day)}>Dodaj do kalendarza</button>
        <button disabled={busy} onClick={onReject}>Nie trzeba</button>
      </div>
    </li>
  )
}

function OccurrenceRow({ occurrence: o, health }: { occurrence: Occurrence; health: Health }) {
  const { garden } = useGarden()
  return (
    <li className="entry">
      <span className="entry-icon">{problemIcon(health, o.problem_id)}</span>
      <span>
        <Link to={`?wystapienie=${o.id}`}>{problemName(health, o.problem_id)}</Link>
        <small>{placeOfProblem(garden, o)}</small>
        <small>{noticed(o, true)}, {summary(o)}</small>
      </span>
      <Status occurrence={o} />
    </li>
  )
}

function Status({ occurrence: o }: { occurrence: Occurrence }) {
  return (
    <span className="states">
      {o.problem_id && <span className="state">{DIAGNOSES[o.diagnosis]}</span>}
      <span className={{ active: 'state bad', watched: 'state', resolved: 'state good' }[o.status]}>{STATUSES[o.status]}</span>
    </span>
  )
}

/** A product used without any problem. */
function UseRow({ use, health, busy, act }: Pick<Shared, 'health' | 'busy' | 'act'> & { use: Treatment }) {
  const { garden, calls } = useGarden()
  return (
    <li className="entry">
      <span className="entry-icon">{EVENT_ICONS.treatment}</span>
      <span>
        Użyto: {treatmentName(health, use)}
        <small>{placeOfHealth(garden, use)}</small>
        <small>{[relativeDay(use.done_on), use.dose && `dawka: ${use.dose}`, use.effect && EFFECTS[use.effect]].filter(Boolean).join(', ')}</small>
        {use.notes && <small className="note">{use.notes}</small>}
      </span>
      <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => void act(() => calls.deleteTreatment(use.id))}>Usuń</ConfirmButton>
    </li>
  )
}

/** A preventive check; it has no page of its own. */
function PreventiveRow({ check, health, busy, act }: Pick<Shared, 'health' | 'busy' | 'act'> & { check: Check }) {
  const { garden } = useGarden()
  const [editing, setEditing] = useState(false)
  return (
    <li className="entry">
      <span className="entry-icon">{CHECK_ICON}</span>
      <span>
        Kontrola: {problemName(health, check.problem_id)}
        <small>{plantName(garden, check.plant_id, check.species_id ?? undefined)}</small>
        <small>{relativeDay(check.checked_on)}</small>
        {check.notes && <small className="note">{check.notes}</small>}
        <Photos photos={health.photos.filter((p) => p.check_id === check.id)} busy={busy} act={act} />
        <button className="quiet edit" onClick={() => setEditing(true)}>Zmień</button>
      </span>
      <span className={check.result === 'no_symptoms' ? 'state good' : 'state bad'}>{RESULTS[check.result]}</span>
      {editing && <EditCheck check={check} busy={busy} act={act} onClose={() => setEditing(false)} />}
    </li>
  )
}

function EditCheck({ check, busy, act, onClose }: Pick<Shared, 'busy' | 'act'> & { check: Check; onClose: () => void }) {
  const { calls } = useGarden()
  return (
    <Dialog title="Zmień kontrolę" onClose={onClose}>
      <CheckForm preventive={!check.occurrence_id} initial={check} busy={busy} onSubmit={async (body) => (await act(() => calls.updateCheck(check.id, body))) && onClose()} />
      <div className="dialog-foot">
        <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => void act(() => calls.deleteCheck(check.id))}>Usuń kontrolę</ConfirmButton>
      </div>
    </Dialog>
  )
}

type Open = { form: 'edit' | 'treatment' | 'check' | 'reminder' | 'photos' } | { form: 'change'; treatment: Treatment } | { form: 'change'; check: Check }

/** One occurrence: when it was noticed, each treatment and each check. */
function OccurrenceDetails({ occurrence: o, health, busy, act, send }: Shared & { occurrence: Occurrence }) {
  const { garden, calls } = useGarden()
  const [, setParams] = useSearchParams()
  const [open, setOpen] = useState<Open | null>(null)
  const [files, setFiles] = useState<File[]>([])
  const close = () => {
    setOpen(null)
    setFiles([])
  }
  const save = async (action: () => Promise<unknown>) => (await act(action)) && close()
  const photos = (check: string | null) => (
    <Photos
      photos={health.photos.filter((p) => p.occurrence_id === o.id && p.check_id === check)}
      busy={busy}
      act={act}
    />
  )
  const reminders = health.reminders.filter((t) => t.occurrence_id === o.id)
  const name = problemName(health, o.problem_id)
  const product = (id: string) => <Link to={`?srodek=${id}`}>{health.products.find((p) => p.id === id)?.name}</Link>
  const about = health.problems.find((p) => p.id === o.problem_id)?.notes
  return (
    <>
      <p><Link to="?">‹ Cała historia</Link></p>
      <section className="occurrence">
        <header className="section-head">
          <h2>{name}</h2>
          <Status occurrence={o} />
        </header>
        <p>
          {placeOfProblem(garden, o)}
          {o.plant_id && <small className="links"><Link to={`?roslina=${o.plant_id}`}>Historia rośliny</Link> <Link to={`..?gatunek=${o.species_id}`} relative="path">Na planie</Link></small>}
          {o.problem_id && <small className="links"><Link to={`?problem=${o.problem_id}`}>Ten sam problem na innych roślinach i w innych latach</Link></small>}
        </p>
        {about && <p className="hint care">{about}</p>}
        <div className="buttons" role="group" aria-label="Stan">
          {keys(STATUSES).map((s) => (
            <button key={s} aria-pressed={s === o.status} disabled={busy} onClick={() => void act(() => calls.updateOccurrence(o.id, { status: s }))}>{STATUSES[s]}</button>
          ))}
        </div>
        <div className="buttons">
          <button className="primary" onClick={() => setOpen({ form: 'treatment' })}>Zapisz zabieg</button>
          <button className="primary" onClick={() => setOpen({ form: 'check' })}>Zapisz kontrolę</button>
          <button onClick={() => setOpen({ form: 'reminder' })}>Zaplanuj kontrolę</button>
          <button onClick={() => setOpen({ form: 'photos' })}>Dodaj zdjęcia</button>
          <button onClick={() => setOpen({ form: 'edit' })}>{o.problem_id ? 'Zmień lub popraw rozpoznanie' : 'Ustal rozpoznanie'}</button>
        </div>
        <ul className="entries">
          <TimelineRow icon={EVENT_ICONS.noticed} title="Zauważono" day={noticed(o)} notes={o.symptoms} details={[o.severity && `nasilenie: ${SEVERITIES[o.severity].toLocaleLowerCase('pl')}`]}>
            {photos(null)}
          </TimelineRow>
          {steps(o).map((s) => (s.kind === 'treatment' ? (
            <TimelineRow
              key={s.treatment.id}
              icon={EVENT_ICONS.treatment}
              title={s.treatment.product_id ? <>Zabieg: {product(s.treatment.product_id)}</> : `Zabieg: ${treatmentName(health, s.treatment)}`}
              day={fullDay(s.date)}
              details={[s.treatment.product_id && s.treatment.method, s.treatment.dose && `dawka: ${s.treatment.dose}`, s.treatment.effect && EFFECTS[s.treatment.effect]]}
              notes={s.treatment.notes}
              onEdit={() => setOpen({ form: 'change', treatment: s.treatment })}
            />
          ) : (
            <TimelineRow
              key={s.check.id}
              icon={EVENT_ICONS.check}
              title={`Kontrola: ${RESULTS[s.check.result].toLocaleLowerCase('pl')}`}
              day={fullDay(s.date)}
              details={[s.check.severity && `nasilenie: ${SEVERITIES[s.check.severity].toLocaleLowerCase('pl')}`]}
              notes={s.check.notes}
              onEdit={() => setOpen({ form: 'change', check: s.check })}
            >
              {photos(s.check.id)}
            </TimelineRow>
          )))}
          {reminders.map((t) => (
            <li key={t.id} className="entry later">
              <span className="entry-icon">{CHECK_ICON}</span>
              <span>Zaplanowana kontrola<small>{relativeDay(t.due_on)}</small></span>
              <Link to={`?wystapienie=${o.id}&zadanie=${t.id}`}>Zapisz wynik</Link>
            </li>
          ))}
        </ul>
      </section>

      {open?.form === 'edit' && (
        <Dialog title="Zmień wpis" onClose={close}>
          <OccurrenceForm
            garden={garden}
            health={health}
            initial={{ ...o, plant_id: o.plant_id ?? '', noticed_on: o.noticed_on ?? undefined }}
            editing={o}
            busy={busy}
            onSubmit={(body, problem) => save(async () => {
              const { plant_id, noticed_on, ...rest } = { ...body, problem_id: await problemId(calls, health, body, problem) }
              await calls.updateOccurrence(o.id, { ...rest, ...(plant_id && plant_id !== o.plant_id && { plant_id }), ...(noticed_on && { noticed_on }) })
            })}
          />
          <div className="dialog-foot">
            <ConfirmButton
              confirm="Usunąć razem z zabiegami i kontrolami?"
              disabled={busy}
              onConfirm={async () => (await act(() => calls.deleteOccurrence(o.id))) && setParams(o.plant_id ? { roslina: o.plant_id } : {})}
            >
              Usuń wpis
            </ConfirmButton>
          </div>
        </Dialog>
      )}
      {open?.form === 'treatment' && (
        <Dialog title="Zapisz zabieg" onClose={close}>
          <TreatmentForm health={health} busy={busy} onSubmit={(body) => save(() => calls.createTreatment({ occurrence_id: o.id, ...body }))} />
        </Dialog>
      )}
      {open?.form === 'check' && (
        <Dialog title="Zapisz kontrolę" onClose={close}>
          <CheckForm
            preventive={false}
            busy={busy}
            onSubmit={(body, chosen) => save(async () => {
              const check = await calls.createCheck({ occurrence_id: o.id, ...body })
              await send(chosen, body.checked_on, { check_id: check.id })
            })}
          />
        </Dialog>
      )}
      {open?.form === 'reminder' && (
        <Dialog title="Zaplanuj kontrolę" onClose={close}>
          <ReminderForm
            busy={busy}
            onSubmit={(day) => save(() => calls.createTask({
              kind: 'other', notes: `Kontrola (${name}).`, area_id: null, species_id: o.plant_id ? null : o.species_id, plant_id: o.plant_id, due_on: day, done_on: null,
              repeat_days: null, occurrence_id: o.id,
            }))}
          />
        </Dialog>
      )}
      {open?.form === 'photos' && (
        <Dialog title="Dodaj zdjęcia" onClose={close}>
          <p className="hint">Trafią do dnia zauważenia. Zdjęcia do porównania dodaj, zapisując kontrolę.</p>
          <PhotoPicker label="Zdjęcia objawów" files={files} onChange={setFiles} />
          <div><button className="primary" disabled={busy || files.length === 0} onClick={() => save(() => send(files, o.noticed_on ?? today(), { occurrence_id: o.id }))}>Wyślij</button></div>
        </Dialog>
      )}
      {open?.form === 'change' && ('check' in open ? <EditCheck check={open.check} busy={busy} act={act} onClose={close} /> : (
        <Dialog title="Zmień zabieg" onClose={close}>
          <TreatmentForm health={health} initial={open.treatment} busy={busy} onSubmit={(body) => save(() => calls.updateTreatment(open.treatment.id, body))} />
          <div className="dialog-foot">
            <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={() => void save(() => calls.deleteTreatment(open.treatment.id))}>Usuń zabieg</ConfirmButton>
          </div>
        </Dialog>
      ))}
    </>
  )
}

function TimelineRow({ icon, title, day, details, notes, onEdit, children }: {
  icon: string
  title: ReactNode
  day: string
  details: (string | null | false)[]
  notes: string | null
  onEdit?: () => void
  children?: ReactNode
}) {
  return (
    <li className="entry">
      <span className="entry-icon">{icon}</span>
      <span>
        {title}
        <small>{[day, ...details].filter(Boolean).join(', ')}</small>
        {notes && <small className="note">{notes}</small>}
        {children}
      </span>
      {onEdit && <button className="quiet" onClick={onEdit}>Zmień</button>}
    </li>
  )
}

function Products({ health, busy, act, send }: Shared) {
  const { calls } = useGarden()
  const [all, setAll] = useState(false)
  const [editing, setEditing] = useState<Product | 'new' | null>(null)
  const now = today()
  const shown = health.products.filter((p) => all || isAvailable(p, now))
  const hidden = health.products.length - shown.length
  const existing = editing === 'new' || !editing ? undefined : editing
  const labels = health.photos.filter((p) => existing && p.product_id === existing.id)
  const uses = (id: string) => [...health.occurrences.flatMap((o) => o.treatments), ...health.uses].filter((t) => t.product_id === id).length
  return (
    <section>
      <header className="section-head">
        <h2>Moje środki</h2>
        <button className="primary" onClick={() => setEditing('new')}>Dodaj środek</button>
      </header>
      {health.products.length > 0 && (
        <label className="check"><input type="checkbox" checked={!all} onChange={(e) => setAll(!e.target.checked)} /> Tylko dostępne{hidden > 0 && ` (ukryte: ${hidden})`}</label>
      )}
      {shown.length === 0 && <p className="hint">{hidden > 0 ? 'Nie masz teraz dostępnych środków.' : 'Zapisz, co masz w domu: na mszyce, na choroby grzybowe i inne.'}</p>}
      <ul className="entries">
        {shown.map((p) => (
          <li key={p.id} className="entry">
            <span className="entry-icon">{EVENT_ICONS.treatment}</span>
            <span>
              {p.name}
              <small>{[p.homemade ? 'Własny preparat' : CATEGORIES[p.category], p.purpose, p.active_substance].filter(Boolean).join(', ')}</small>
              <small>{[amountOf(p), p.expires_on && `ważny do ${fullDay(p.expires_on)}`, p.opened_on && `otwarty ${fullDay(p.opened_on)}`].filter(Boolean).join(', ')}</small>
              {uses(p.id) > 0 && <small><Link to={`?srodek=${p.id}`}>Użyty: {count(uses(p.id), 'raz', 'razy', 'razy')}</Link></small>}
            </span>
            {p.used_up_on ? <span className="state">Zużyty</span> : isExpired(p, now) && <span className="state bad">Po terminie</span>}
            <button className="quiet" onClick={() => setEditing(p)}>Zmień</button>
          </li>
        ))}
      </ul>
      {editing && (
        <Dialog title={existing?.name ?? 'Nowy środek'} onClose={() => setEditing(null)}>
          <Photos photos={labels} busy={busy} act={act} />
          {existing?.homemade && (
            <div className="recipe">
              {([['Składniki', existing.ingredients], ['Przygotowanie', existing.recipe], ['Czas przygotowania', existing.preparation_time]] as const).map(([label, text]) => text && (
                <p key={label} className="note"><strong>{label}</strong><br />{text}</p>
              ))}
            </div>
          )}
          <ProductForm
            initial={existing}
            busy={busy}
            onSubmit={async (body, photos) => {
              const done = await act(async () => {
                const saved = existing ? await calls.updateProduct(existing.id, body) : await calls.createProduct(body)
                await send(photos, now, { product_id: saved.id })
              })
              if (done) setEditing(null)
            }}
          />
          {existing && uses(existing.id) === 0 && (
            <div className="dialog-foot">
              <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={async () => (await act(() => calls.deleteProduct(existing.id))) && setEditing(null)}>Usuń środek</ConfirmButton>
            </div>
          )}
        </Dialog>
      )}
    </section>
  )
}

function Problems({ health, busy, act }: Shared) {
  const { calls } = useGarden()
  const [editing, setEditing] = useState<Problem | 'new' | null>(null)
  const existing = editing === 'new' || !editing ? undefined : editing
  const seen = (id: string) => health.occurrences.filter((o) => o.problem_id === id)
  const used = (id: string) => seen(id).length > 0 || health.preventive_checks.some((c) => c.problem_id === id)
  const unknown = health.occurrences.filter((o) => !o.problem_id).length
  return (
    <section>
      <header className="section-head">
        <h2>Szkodniki i choroby</h2>
        <button className="primary" onClick={() => setEditing('new')}>Dodaj do listy</button>
      </header>
      <p className="hint">Z tej listy wybierasz, zapisując problem na roślinie. Każdy może wystąpić wiele razy, na różnych roślinach.</p>
      <ul className="entries">
        {health.problems.map((p) => {
          const times = seen(p.id)
          return (
            <li key={p.id} className="entry">
              <span className="entry-icon">{PROBLEM_ICONS[p.kind]}</span>
              <span>
                {p.name}
                <small>{PROBLEM_KINDS[p.kind]}</small>
                {times.length > 0 && <small><Link to={`?problem=${p.id}`}>{count(times.length, 'wystąpienie', 'wystąpienia', 'wystąpień')}</Link>, ostatnio {noticed(times.at(-1)!, true)}</small>}
              </span>
              <button className="quiet" onClick={() => setEditing(p)}>Zmień</button>
            </li>
          )
        })}
      </ul>
      {unknown > 0 && <p className="hint">{UNKNOWN_PROBLEM}: {count(unknown, 'wpis czeka', 'wpisy czekają', 'wpisów czeka')} w historii na rozpoznanie.</p>}
      {editing && (
        <Dialog title={existing?.name ?? 'Nowy szkodnik lub choroba'} onClose={() => setEditing(null)}>
          <ProblemForm
            initial={existing}
            busy={busy}
            onSubmit={async (body) => (await act(() => (existing ? calls.updateProblem(existing.id, body) : calls.createProblem(body)))) && setEditing(null)}
          />
          {existing && !used(existing.id) && (
            <div className="dialog-foot">
              <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={async () => (await act(() => calls.deleteProblem(existing.id))) && setEditing(null)}>Usuń z listy</ConfirmButton>
            </div>
          )}
        </Dialog>
      )}
    </section>
  )
}
