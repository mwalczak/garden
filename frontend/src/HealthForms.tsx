import { type FormEvent, useState } from 'react'
import type {
  Check, CheckFindings, CheckResult, Diagnosis, Garden, Health, NewOccurrence, NewProblem, NewProduct, NewTreatment, Occurrence, Problem, ProblemKind, Product,
  ProductCategory, Severity, Treatment,
} from './api'
import { addDays, today } from './dates'
import { CATEGORIES, DIAGNOSES, isAvailable, noticed, OCCURRENCE_RESULTS, placeOfProblem, plantName, PREVENTIVE_RESULTS, PROBLEM_KINDS, RESULTS, SEVERITIES } from './health'
import { keys } from './labels'
import { PhotoPicker } from './Photos'
import { Field } from './ui'

const text = (value: string) => value.trim() || null
const byName = (a: [string, string], b: [string, string]) => a[1].slice(2).localeCompare(b[1].slice(2), 'pl', { numeric: true })

function SeverityField({ value, onChange }: { value: Severity | null; onChange: (severity: Severity | null) => void }) {
  return (
    <Field label="Nasilenie">
      <select value={value ?? ''} onChange={(e) => onChange((e.target.value || null) as Severity | null)}>
        <option value="">nie określam</option>
        {keys(SEVERITIES).map((s) => <option key={s} value={s}>{SEVERITIES[s]}</option>)}
      </select>
    </Field>
  )
}

/** Where a problem is chosen, `new` stands for one that is not on the list yet. */
const NEW = 'new'

/** Records a problem seen on a plant, or changes it, e.g. its diagnosis. */
export function OccurrenceForm({ garden, health, initial, editing, busy, onSubmit }: {
  garden: Garden
  health: Health
  initial: Partial<NewOccurrence>
  editing?: Occurrence
  busy: boolean
  /** A new problem is added to the list first. */
  onSubmit: (body: NewOccurrence, problem: NewProblem | null, photos: File[]) => void
}) {
  const [plant, setPlant] = useState(initial.plant_id ?? '')
  const [problem, setProblem] = useState(initial.problem_id ?? '')
  const [newProblem, setNewProblem] = useState<{ name: string; kind: ProblemKind }>({ name: '', kind: 'pest' })
  const [sure, setSure] = useState<Diagnosis>(initial.problem_id ? initial.diagnosis ?? 'suspected' : 'suspected')
  const [noticedOn, setNoticedOn] = useState(initial.noticed_on ?? (editing ? '' : today()))
  const [symptoms, setSymptoms] = useState(initial.symptoms ?? '')
  const [severity, setSeverity] = useState(initial.severity ?? null)
  const [photos, setPhotos] = useState<File[]>([])
  // One in the archive only when the form is already about it.
  const plants = [...garden.plants, ...garden.archived_plants.filter((p) => p.id === initial.plant_id)].map((p): [string, string] => [p.id, plantName(garden, p.id)]).sort(byName)

  const submit = (e: FormEvent) => {
    e.preventDefault()
    const adding = problem === NEW ? { ...newProblem, name: newProblem.name.trim(), notes: null } : null
    onSubmit({
      plant_id: plant,
      problem_id: problem === NEW ? null : problem || null,
      diagnosis: problem ? sure : 'undetermined',
      noticed_on: noticedOn,
      symptoms: text(symptoms),
      severity,
    }, adding, photos)
  }
  return (
    <form onSubmit={submit}>
      <Field label="Roślina">
        <select required={!editing} value={plant} onChange={(e) => setPlant(e.target.value)}>
          {/* An edited one may be about a plant that is no longer on the plan. */}
          {!initial.plant_id && <option value="">{editing ? placeOfProblem(garden, editing) : 'Wybierz roślinę z planu'}</option>}
          {plants.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
        </select>
      </Field>
      <div className="row">
        <Field label="Co to jest">
          <select value={problem} onChange={(e) => setProblem(e.target.value)}>
            <option value="">Jeszcze nie wiem</option>
            {health.problems.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
            <option value={NEW}>Nowy na liście…</option>
          </select>
        </Field>
        {problem && (
          <Field label="Rozpoznanie">
            <select value={sure} onChange={(e) => setSure(e.target.value as Diagnosis)}>
              <option value="suspected">{DIAGNOSES.suspected}</option>
              <option value="confirmed">{DIAGNOSES.confirmed}</option>
            </select>
          </Field>
        )}
      </div>
      {problem === NEW && (
        <div className="row">
          <Field label="Nazwa, np. Mszyce">
            <input required maxLength={100} value={newProblem.name} onChange={(e) => setNewProblem({ ...newProblem, name: e.target.value })} />
          </Field>
          <KindField value={newProblem.kind} onChange={(kind) => setNewProblem({ ...newProblem, kind })} />
        </div>
      )}
      <div className="row">
        {/* One of an unknown day stays so, unless a day is chosen. */}
        <Field label={editing && !editing.noticed_on ? `Zauważone (${noticed(editing)})` : 'Zauważone'}>
          <input type="date" required={!editing || editing.noticed_on !== null} value={noticedOn} onChange={(e) => setNoticedOn(e.target.value)} />
        </Field>
        <SeverityField value={severity} onChange={setSeverity} />
      </div>
      <Field label="Objawy">
        <textarea rows={3} maxLength={4000} placeholder="Np. zwinięte liście, lepki nalot od spodu" value={symptoms} onChange={(e) => setSymptoms(e.target.value)} />
      </Field>
      {!editing && <PhotoPicker label="Zdjęcia objawów" files={photos} onChange={setPhotos} />}
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}

function KindField({ value, onChange }: { value: ProblemKind; onChange: (kind: ProblemKind) => void }) {
  return (
    <Field label="Rodzaj">
      <select value={value} onChange={(e) => onChange(e.target.value as ProblemKind)}>
        {keys(PROBLEM_KINDS).map((k) => <option key={k} value={k}>{PROBLEM_KINDS[k]}</option>)}
      </select>
    </Field>
  )
}

/** Records a treatment that was really done. */
export function TreatmentForm({ health, initial, busy, onSubmit }: {
  health: Health
  initial?: Treatment
  busy: boolean
  onSubmit: (body: Omit<NewTreatment, 'occurrence_id'>) => void
}) {
  const [doneOn, setDoneOn] = useState(initial?.done_on ?? today())
  const [product, setProduct] = useState(initial?.product_id ?? '')
  const [method, setMethod] = useState(initial?.method ?? '')
  const [dose, setDose] = useState(initial?.dose ?? '')
  const [notes, setNotes] = useState(initial?.notes ?? '')
  const available = health.products.filter((p) => isAvailable(p, today()))
  const others = health.products.filter((p) => !available.includes(p))
  const options = (products: Product[]) => products.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ done_on: doneOn, product_id: product || null, method: text(method), dose: product ? text(dose) : null, notes: text(notes) })
  }
  return (
    <form onSubmit={submit}>
      <p className="hint">Zapisz to, co naprawdę zostało zrobione. Plany i zalecenia dodawaj jako pracę w kalendarzu.</p>
      <div className="row">
        <Field label="Kiedy">
          <input type="date" required value={doneOn} onChange={(e) => setDoneOn(e.target.value)} />
        </Field>
        <Field label="Środek">
          <select value={product} onChange={(e) => setProduct(e.target.value)}>
            <option value="">bez środka</option>
            {options(available)}
            {others.length > 0 && <optgroup label="Zużyte lub po terminie">{options(others)}</optgroup>}
          </select>
        </Field>
      </div>
      <div className="row">
        <Field label={product ? 'Sposób (opcjonalnie)' : 'Co zrobiono'}>
          <input required={!product} maxLength={500} placeholder={product ? 'np. oprysk od spodu liści' : 'np. spłukanie wodą, usunięcie liści'} value={method} onChange={(e) => setMethod(e.target.value)} />
        </Field>
        {product && (
          <Field label="Użyta dawka">
            <input maxLength={200} placeholder="np. 2 ml na 1 l wody" value={dose} onChange={(e) => setDose(e.target.value)} />
          </Field>
        )}
      </div>
      <Field label="Uwagi">
        <textarea rows={2} maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </Field>
      <button className="primary" disabled={busy}>Zapisz zabieg</button>
    </form>
  )
}

/** Records a check of an occurrence, or a preventive one. */
export function CheckForm({ preventive, initial, busy, onSubmit }: {
  preventive: boolean
  initial?: Check
  busy: boolean
  onSubmit: (body: CheckFindings, photos: File[]) => void
}) {
  const [checkedOn, setCheckedOn] = useState(initial?.checked_on ?? today())
  const [result, setResult] = useState<CheckResult | null>(initial?.result ?? null)
  const [severity, setSeverity] = useState(initial?.severity ?? null)
  const [notes, setNotes] = useState(initial?.notes ?? '')
  const [photos, setPhotos] = useState<File[]>([])
  const clean = result === 'resolved' || result === 'no_symptoms'
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (result) onSubmit({ checked_on: checkedOn, result, severity: clean ? null : severity, notes: text(notes) }, photos)
  }
  return (
    <form onSubmit={submit}>
      <fieldset className="choices">
        <legend>Wynik</legend>
        <div className="buttons">
          {(preventive ? PREVENTIVE_RESULTS : OCCURRENCE_RESULTS).map((r) => (
            <button key={r} type="button" aria-pressed={r === result} onClick={() => setResult(r)}>{RESULTS[r]}</button>
          ))}
        </div>
      </fieldset>
      <div className="row">
        <Field label="Dzień kontroli">
          <input type="date" required value={checkedOn} onChange={(e) => setCheckedOn(e.target.value)} />
        </Field>
        {!clean && <SeverityField value={severity} onChange={setSeverity} />}
      </div>
      <Field label="Uwagi">
        <textarea rows={2} maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </Field>
      {!initial && <PhotoPicker label="Zdjęcia do porównania" files={photos} onChange={setPhotos} />}
      <button className="primary" disabled={busy || !result}>Zapisz kontrolę</button>
    </form>
  )
}

/** Plans a check in the calendar. */
export function ReminderForm({ busy, onSubmit }: { busy: boolean; onSubmit: (day: string) => void }) {
  const [day, setDay] = useState(addDays(today(), 7))
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit(day)
  }
  return (
    <form onSubmit={submit}>
      <p className="hint">W kalendarzu pojawi się przypomnienie, żeby obejrzeć roślinę.</p>
      <Field label="Dzień">
        <input type="date" required min={today()} value={day} onChange={(e) => setDay(e.target.value)} />
      </Field>
      <button className="primary" disabled={busy}>Dodaj do kalendarza</button>
    </form>
  )
}

export function ProductForm({ initial, busy, onSubmit }: {
  initial?: Product
  busy: boolean
  onSubmit: (body: NewProduct, photos: File[]) => void
}) {
  const [name, setName] = useState(initial?.name ?? '')
  const [category, setCategory] = useState<ProductCategory>(initial?.category ?? 'protection')
  const [openedOn, setOpenedOn] = useState(initial?.opened_on ?? '')
  const [substance, setSubstance] = useState(initial?.active_substance ?? '')
  const [purpose, setPurpose] = useState(initial?.purpose ?? '')
  const [amount, setAmount] = useState(initial?.amount?.toString() ?? '')
  const [unit, setUnit] = useState(initial?.unit ?? 'ml')
  const [expiresOn, setExpiresOn] = useState(initial?.expires_on ?? '')
  const [usedUp, setUsedUp] = useState(initial?.used_up_on ?? null)
  const [notes, setNotes] = useState(initial?.notes ?? '')
  const [photos, setPhotos] = useState<File[]>([])
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({
      name: name.trim(),
      category,
      active_substance: text(substance),
      purpose: text(purpose),
      amount: amount === '' ? null : Number(amount),
      unit: amount === '' ? null : text(unit),
      expires_on: expiresOn || null,
      opened_on: openedOn || null,
      used_up_on: usedUp,
      notes: text(notes),
    }, photos)
  }
  return (
    <form onSubmit={submit}>
      <Field label="Nazwa">
        <input required maxLength={200} value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
      <Field label="Rodzaj">
        <select value={category} onChange={(e) => setCategory(e.target.value as ProductCategory)}>
          {keys(CATEGORIES).map((c) => <option key={c} value={c}>{CATEGORIES[c]}</option>)}
        </select>
      </Field>
      <Field label="Substancja czynna">
        <input maxLength={300} value={substance} onChange={(e) => setSubstance(e.target.value)} />
      </Field>
      <Field label="Zastosowanie">
        <input maxLength={1000} placeholder="np. mszyce, choroby grzybowe" value={purpose} onChange={(e) => setPurpose(e.target.value)} />
      </Field>
      <div className="row">
        <Field label="Ilość">
          <input type="number" min={0} step="any" value={amount} onChange={(e) => setAmount(e.target.value)} />
        </Field>
        <Field label="Jednostka">
          <input maxLength={20} list="units" value={unit} onChange={(e) => setUnit(e.target.value)} />
          <datalist id="units">{['ml', 'l', 'g', 'kg', 'szt.', 'saszetki'].map((u) => <option key={u} value={u} />)}</datalist>
        </Field>
        <Field label="Ważny do">
          <input type="date" value={expiresOn} onChange={(e) => setExpiresOn(e.target.value)} />
        </Field>
        <Field label="Otwarty">
          <input type="date" value={openedOn} onChange={(e) => setOpenedOn(e.target.value)} />
        </Field>
      </div>
      <Field label="Notatki">
        <textarea rows={2} maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </Field>
      <label className="check">
        <input type="checkbox" checked={usedUp !== null} onChange={(e) => setUsedUp(e.target.checked ? initial?.used_up_on ?? today() : null)} />
        Zużyty (zostaje w historii zabiegów)
      </label>
      <PhotoPicker label="Zdjęcia etykiety" files={photos} onChange={setPhotos} />
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}

export function ProblemForm({ initial, busy, onSubmit }: { initial?: Problem; busy: boolean; onSubmit: (body: NewProblem) => void }) {
  const [name, setName] = useState(initial?.name ?? '')
  const [kind, setKind] = useState<ProblemKind>(initial?.kind ?? 'pest')
  const [notes, setNotes] = useState(initial?.notes ?? '')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ name: name.trim(), kind, notes: text(notes) })
  }
  return (
    <form onSubmit={submit}>
      <div className="row">
        <Field label="Nazwa">
          <input required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
        </Field>
        <KindField value={kind} onChange={setKind} />
      </div>
      <Field label="Jak rozpoznać i co pomaga">
        <textarea rows={4} maxLength={4000} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </Field>
      <button className="primary" disabled={busy}>Zapisz</button>
    </form>
  )
}
