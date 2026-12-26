import type { Check, CheckResult, Diagnosis, Garden, Health, HealthEvent, Occurrence, Plant, ProblemKind, Product, Severity, Species, Task, Treatment } from './api'
import { addDays } from './dates'
import { count, TASK_KINDS } from './labels'

export const PROBLEM_KINDS: Record<ProblemKind, string> = { pest: 'Szkodnik', disease: 'Choroba', other: 'Inny problem' }
export const DIAGNOSES: Record<Diagnosis, string> = { undetermined: 'Nieustalone', suspected: 'Podejrzenie', confirmed: 'Potwierdzone' }
export const SEVERITIES: Record<Severity, string> = { mild: 'Słabe', moderate: 'Średnie', severe: 'Silne' }
export const RESULTS: Record<CheckResult, string> = {
  improved: 'Poprawa',
  unchanged: 'Bez zmian',
  worse: 'Pogorszenie',
  resolved: 'Problem ustąpił',
  no_symptoms: 'Bez objawów',
  symptoms: 'Są objawy',
}
export const OCCURRENCE_RESULTS = ['improved', 'unchanged', 'worse', 'resolved'] as const
export const PREVENTIVE_RESULTS = ['no_symptoms', 'symptoms'] as const
export const PROBLEM_ICONS: Record<ProblemKind, string> = { pest: '🐛', disease: '🍂', other: '❔' }
export const problemIcon = (health: Health, id: string | null) => PROBLEM_ICONS[health.problems.find((p) => p.id === id)?.kind ?? 'other']
export const UNKNOWN_PROBLEM = 'Nieustalony problem'
export const CHECK_ICON = '🔎'
export const EVENT_ICONS: Record<HealthEvent['kind'], string> = { noticed: '🐛', treatment: '🧴', check: CHECK_ICON }

/** What a task is called; one about a problem is a check of it. */
export const kindOf = (task: Task) => (task.occurrence_id || task.problem_id ? { label: 'Kontrola', icon: CHECK_ICON } : TASK_KINDS[task.kind])

export const isExpired = (p: Product, now: string) => p.expires_on !== null && p.expires_on < now
export const isAvailable = (p: Product, now: string) => p.used_up_on === null && !isExpired(p, now)
export const amountOf = (p: Product) =>
  p.amount === null ? null : [p.amount.toLocaleString('pl'), p.unit].filter(Boolean).join(' ')

export function speciesName(garden: Garden, id: string | null | undefined): string {
  const species = garden.species.find((s) => s.id === id)
  return species ? `${species.emoji} ${species.name}` : 'Roślina'
}

/** Refuses a new species of the same name as one in the archive, where it wouldn't be seen on the list. */
export function checkArchive(garden: Garden, name: string) {
  const same = (s: Species) => s.archived_at && s.name.toLocaleLowerCase('pl') === name.trim().toLocaleLowerCase('pl')
  if (garden.species.some(same)) throw new Error('Ta roślina jest w archiwum. Przywróć ją w zakładce Rośliny.')
}

/** A plant on the plan or in the archive. */
export const findPlant = (garden: Garden, id: string | null | undefined) =>
  garden.plants.find((p) => p.id === id) ?? garden.archived_plants.find((p) => p.id === id)

/** Tells a plant from others of its species by where it stands, e.g. "🌹 Róża, Przód (2,5 m od lewej, 1 m od góry)". */
export function plantName(garden: Garden, id: string | null, speciesId?: string): string {
  const plant = findPlant(garden, id)
  if (!plant) return `${speciesName(garden, speciesId)}, już nie na planie`
  return plant.archived_at ? `${placedName(garden, plant, garden.archived_plants)}, w archiwum` : placedName(garden, plant, garden.plants)
}

function placedName(garden: Garden, plant: Plant, among: Plant[]): string {
  const name = speciesName(garden, plant.species_id)
  const same = among.filter((p) => p.species_id === plant.species_id)
  if (same.length === 1) return name
  const area = garden.areas.find((a) => a.id === plant.area_id)?.name ?? ''
  if (same.filter((p) => p.area_id === plant.area_id).length === 1) return `${name}, ${area}`
  return `${name}, ${area} (${placeOf(plant)})`
}

const metres = (n: number) => n.toLocaleString('pl', { maximumFractionDigits: 1 })
export const placeOf = (plant: Plant) => `${metres(plant.x)} m od lewej, ${metres(plant.y)} m od góry`

export const problemName = (health: Health, id: string | null) =>
  health.problems.find((p) => p.id === id)?.name ?? UNKNOWN_PROBLEM

/** What was done, in a few words. */
export const treatmentName = (health: Health, t: Treatment) =>
  health.products.find((p) => p.id === t.product_id)?.name ?? t.method ?? ''

export interface HistoryFilter { plant?: string | null; problem?: string | null; product?: string | null; year?: string | null }
export type HistoryRecord = { date: string; occurrence: Occurrence; check?: undefined } | { date: string; check: Check; occurrence?: undefined }

/** The history, newest first: occurrences, and preventive checks between them. */
export function history(health: Health, { plant, problem, product, year }: HistoryFilter): HistoryRecord[] {
  const fits = (r: { plant_id: string | null; problem_id: string | null }, date: string) =>
    (!plant || r.plant_id === plant) && (!problem || r.problem_id === problem) && (!year || date.startsWith(year))
  const occurrences = health.occurrences
    .filter((o) => fits(o, o.noticed_on) && (!product || o.treatments.some((t) => t.product_id === product)))
    .map((occurrence) => ({ date: occurrence.noticed_on, occurrence }))
  const checks = product ? [] : health.preventive_checks
    .filter((c) => fits(c, c.checked_on))
    .map((check) => ({ date: check.checked_on, check }))
  return [...occurrences, ...checks].sort((a, b) => b.date.localeCompare(a.date))
}

/** `null` when nobody said how it ended: a problem not looked at for half a year isn't "still there". */
export function state(o: Occurrence, now: string): 'resolved' | 'open' | null {
  if (o.resolved_on) return 'resolved'
  const last = [o.noticed_on, o.treatments.at(-1)?.done_on ?? '', o.checks.at(-1)?.checked_on ?? ''].sort().at(-1)!
  return last >= addDays(now, -180) ? 'open' : null
}

/** How it went so far, e.g. "2 zabiegi, poprawa". */
export function summary(o: Occurrence): string {
  const last = o.checks.at(-1)
  return [
    o.treatments.length > 0 ? count(o.treatments.length, 'zabieg', 'zabiegi', 'zabiegów') : 'bez zabiegów',
    last && RESULTS[last.result].toLocaleLowerCase('pl'),
  ].filter(Boolean).join(', ')
}

export type Step =
  | { kind: 'treatment'; date: string; treatment: Treatment }
  | { kind: 'check'; date: string; check: Check }

/** Treatments and checks of an occurrence in the order they were done. */
export function steps(o: Occurrence): Step[] {
  const treatments = o.treatments.map((treatment): Step => ({ kind: 'treatment', date: treatment.done_on, treatment }))
  const checks = o.checks.map((check): Step => ({ kind: 'check', date: check.checked_on, check }))
  return [...treatments, ...checks].sort((a, b) => a.date.localeCompare(b.date))
}

/** E.g. "Mszyce: zabieg, Szare mydło". */
export function eventName(e: HealthEvent): string {
  const what = e.kind === 'noticed' ? 'zauważono' : e.kind === 'treatment' ? `zabieg, ${e.treatment}` : `kontrola, ${RESULTS[e.result!].toLocaleLowerCase('pl')}`
  return `${e.problem ?? UNKNOWN_PROBLEM}: ${what}`
}

/** What a task concerns, e.g. "🪻 Lawenda, wszystkie". */
export function about(task: Task, garden: Garden): string {
  const name = (id: string | undefined) => {
    const species = garden.species.find((s) => s.id === id)
    return species ? `${species.emoji} ${species.name}` : ''
  }
  if (task.plant_id) return name(findPlant(garden, task.plant_id)?.species_id)
  if (task.species_id) return `${name(task.species_id)}, wszystkie`
  if (task.area_id) return garden.areas.find((a) => a.id === task.area_id)?.name ?? ''
  return 'Cały ogród'
}

/** What a photo or an event is about: a plant, a species, or the garden in general. */
export function plantOrSpecies(garden: Garden, { plant_id, species_id }: { plant_id?: string | null; species_id?: string | null }): string {
  return plant_id ? plantName(garden, plant_id, species_id ?? undefined) : species_id ? speciesName(garden, species_id) : 'Ogród'
}
