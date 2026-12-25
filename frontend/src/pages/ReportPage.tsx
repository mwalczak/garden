import { type FormEvent, useCallback, useEffect, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router'
import { api, type Choice, type CreatedReport, type Report, type ReportComment, type ReportOptions } from '../api'
import { fullDay, toDay } from '../dates'
import { count } from '../labels'
import { addFiles, choosePlatform, MAX_FILES, placeholderFor, statusLabel } from '../reports'
import { Failed, Field, Loading, useAction, useToast } from '../ui'

/** Reporting ideas and bugs in the app. What can be reported comes from the issue tracker. */
export function ReportPage() {
  const [options, setOptions] = useState<ReportOptions | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [sent, setSent] = useState<CreatedReport | null>(null)
  // Changes when the list has to be loaded again.
  const [version, setVersion] = useState(0)
  const load = useCallback(() => {
    setError(null)
    api.reportOptions().then(setOptions, (e: Error) => setError(e.message))
  }, [])
  useEffect(load, [load])

  return (
    <main className="page">
      <header className="intro">
        <h1>Zgłoś błąd lub pomysł</h1>
        <p className="hint">Coś nie działa albo czegoś brakuje w aplikacji? Napisz nam.</p>
      </header>
      {error ? <Failed message={error} retry={load} /> : !options ? <Loading /> : (
        <>
          {sent ? (
            <Sent report={sent} onAnother={() => setSent(null)} />
          ) : (
            <ReportForm
              options={options}
              onSent={setSent}
              // Also after a failure: the report may have arrived all the same.
              onTried={() => setVersion((v) => v + 1)}
            />
          )}
          <ReportList key={version} types={options.issue_types} />
        </>
      )}
    </main>
  )
}

function ReportForm({ options, onSent, onTried }: {
  options: ReportOptions
  onSent: (report: CreatedReport) => void
  onTried: () => void
}) {
  const { busy, run } = useAction()
  const [params] = useSearchParams()
  const [type, setType] = useState(options.issue_types[0]?.id ?? '')
  const [platform, setPlatform] = useState(() => choosePlatform(options.platforms, params.get('platform')))
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [files, setFiles] = useState<File[]>([])
  const similar = useSimilar(title.trim())

  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(async () => {
      const form = new FormData()
      form.append('type', type)
      form.append('title', title.trim())
      if (description.trim()) form.append('description', description.trim())
      if (platform) form.append('platform', platform)
      // The API needs the files last.
      for (const file of files) form.append('files', file, file.name)
      try {
        onSent(await api.sendReport(form))
      } finally {
        onTried()
      }
    })
  }
  return (
    <form className="card report-form" onSubmit={submit}>
      <Chips label="Co zgłaszasz" choices={options.issue_types} value={type} onChange={setType} />
      {options.platforms.length > 1 && (
        <Chips label="Gdzie" choices={options.platforms} value={platform} onChange={setPlatform} />
      )}
      <Field label="W skrócie">
        <input required minLength={3} maxLength={200} autoComplete="off" value={title} onChange={(e) => setTitle(e.target.value)} />
      </Field>
      <div aria-live="polite">
        {similar.length > 0 && (
          <section className="similar">
            <h2>Może to już zgłoszono?</h2>
            <ul>{similar.map((r) => <ReportRow key={r.key} report={r} types={options.issue_types} />)}</ul>
          </section>
        )}
      </div>
      <Field label="Szczegóły">
        <textarea rows={5} maxLength={5000} placeholder={placeholderFor(type)} value={description} onChange={(e) => setDescription(e.target.value)} />
      </Field>
      <FilePicker files={files} onChange={setFiles} />
      <p className="hint">
        Zgłoszenie trafi do naszego systemu zgłoszeń z Twoim imieniem i adresem e-mail. Inni użytkownicy zobaczą jego
        treść, ale nie to, kto je wysłał. Przy pierwszym zgłoszeniu dostaniesz e-mailem klucz do ich śledzenia, a potem
        wiadomość, gdy zmieni się status.
      </p>
      <button className="primary" disabled={busy || title.trim().length < 3}>
        {busy ? 'Wysyłam…' : 'Wyślij zgłoszenie'}
      </button>
    </form>
  )
}

/** Reports like the title being typed. It's only a hint, so nothing is shown when the search fails. */
function useSimilar(title: string): Report[] {
  const [similar, setSimilar] = useState<Report[]>([])
  useEffect(() => {
    if (title.length < 3) {
      setSimilar([])
      return
    }
    let current = true
    const timer = setTimeout(() => {
      api.reports({ q: title, limit: 5 }).then(
        (page) => current && setSimilar(page.items),
        () => current && setSimilar([]),
      )
    }, 350)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [title])
  return similar
}

function Chips({ label, choices, value, onChange }: {
  label: string
  choices: Choice[]
  value: string | null
  onChange: (id: string) => void
}) {
  return (
    <fieldset className="choices">
      <legend>{label}</legend>
      <div className="buttons">
        {choices.map((c) => (
          <button key={c.id} type="button" aria-pressed={c.id === value} onClick={() => onChange(c.id)}>{c.label}</button>
        ))}
      </div>
    </fieldset>
  )
}

function FilePicker({ files, onChange }: { files: File[]; onChange: (files: File[]) => void }) {
  const toast = useToast()
  const previews = useMemo(() => files.map((f) => URL.createObjectURL(f)), [files])
  useEffect(() => () => previews.forEach((url) => URL.revokeObjectURL(url)), [previews])
  const add = (picked: File[]) => {
    const result = addFiles(files, picked)
    onChange(result.files)
    if (result.problems.length > 0) toast(result.problems.join(' '))
  }
  return (
    <fieldset className="choices">
      <legend>Zrzuty ekranu i nagrania (opcjonalnie, do {MAX_FILES} plików po 50 MB)</legend>
      <ul className="files">
        {files.map((f, i) => (
          <li key={previews[i]}>
            {f.type.startsWith('image/') ? <img src={previews[i]} alt="" /> : <span className="film" aria-hidden>▶</span>}
            <span className="file-name">{f.name}</span>
            <button type="button" className="icon" aria-label={`Usuń ${f.name}`} onClick={() => onChange(files.filter((_, j) => j !== i))}>✕</button>
          </li>
        ))}
      </ul>
      {files.length < MAX_FILES && (
        <label className="button file-button">
          Dodaj plik
          <input
            type="file"
            accept="image/*,video/*"
            multiple
            onChange={(e) => {
              add([...(e.target.files ?? [])])
              e.target.value = ''
            }}
          />
        </label>
      )}
    </fieldset>
  )
}

function Sent({ report, onAnother }: { report: CreatedReport; onAnother: () => void }) {
  return (
    <section className="card report-form" role="status">
      <h2>Dziękujemy! Zgłoszenie {report.key}</h2>
      <p>Damy znać mailem, gdy zmieni się jego status.</p>
      {report.failed_files.length > 0 && <p className="problem">Nie udało się dołączyć: {report.failed_files.join(', ')}.</p>}
      <button onClick={onAnother}>Zgłoś coś jeszcze</button>
    </section>
  )
}

const TABS = [['open', 'Otwarte'], ['closed', 'Zamknięte']] as const

function ReportList({ types }: { types: Choice[] }) {
  const [status, setStatus] = useState<'open' | 'closed'>('open')
  return (
    <section className="reports">
      <h2>Już zgłoszone</h2>
      <div className="buttons">
        {TABS.map(([id, label]) => (
          <button key={id} aria-pressed={id === status} onClick={() => setStatus(id)}>{label}</button>
        ))}
      </div>
      <ReportPages key={status} status={status} types={types} />
    </section>
  )
}

function ReportPages({ status, types }: { status: 'open' | 'closed'; types: Choice[] }) {
  const { busy, run } = useAction()
  const [reports, setReports] = useState<Report[] | null>(null)
  const [next, setNext] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => {
    let current = true
    setError(null)
    api.reports({ status }).then(
      (page) => {
        if (!current) return
        setReports(page.items)
        setNext(page.next_offset)
      },
      (e: Error) => current && setError(e.message),
    )
    return () => {
      current = false
    }
  }, [status])
  useEffect(load, [load])
  const more = () =>
    run(async () => {
      const page = await api.reports({ status, offset: next ?? 0 })
      setReports((shown) => {
        const known = new Set(shown?.map((r) => r.key))
        return [...(shown ?? []), ...page.items.filter((r) => !known.has(r.key))]
      })
      setNext(page.next_offset)
    })

  if (error) return <Failed message={error} retry={load} />
  if (!reports) return <Loading />
  return (
    <>
      {reports.length === 0 && next === null && (
        <p className="hint">{status === 'open' ? 'Nie ma otwartych zgłoszeń.' : 'Nie ma jeszcze zamkniętych zgłoszeń.'}</p>
      )}
      <ul>{reports.map((r) => <ReportRow key={r.key} report={r} types={types} full />)}</ul>
      {next !== null && <button disabled={busy} onClick={more}>Pokaż więcej</button>}
    </>
  )
}

function ReportRow({ report, types, full }: { report: Report; types: Choice[]; full?: boolean }) {
  return (
    <li className="report">
      <div>
        <strong>{report.title}</strong>
        <small>{types.find((t) => t.id === report.type)?.label ?? report.type}, {report.key}, {fullDay(toDay(new Date(report.created_at)))}</small>
        {full && report.description && <p>{report.description}</p>}
        {full && report.comment_count > 0 && <Comments report={report} />}
      </div>
      <span className="status">{statusLabel(report.status)}</span>
    </li>
  )
}

function Comments({ report }: { report: Report }) {
  const { busy, run } = useAction()
  const [open, setOpen] = useState(false)
  const [comments, setComments] = useState<ReportComment[] | null>(null)
  const toggle = () =>
    run(async () => {
      if (!open && !comments) setComments(await api.reportComments(report.key))
      setOpen(!open)
    })
  return (
    <>
      <button className="quiet comments-button" aria-expanded={open} disabled={busy} onClick={toggle}>
        {open ? 'Ukryj komentarze' : count(report.comment_count, 'komentarz', 'komentarze', 'komentarzy')}
      </button>
      {open && (
        <ul className="comments">
          {comments?.map((c) => (
            <li key={c.id}>
              <small>{c.author ?? 'Zespół'}, {fullDay(toDay(new Date(c.created_at)))}</small>
              <p>{c.body}</p>
            </li>
          ))}
        </ul>
      )}
    </>
  )
}
