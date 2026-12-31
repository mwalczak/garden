// The API's types and calls. Its full description: <API>/docs.

import { shrink } from './shrink'

export type Zone =
  | 'grass' | 'foil' | 'gravel' | 'path' | 'patio' | 'flowerbed' | 'water' | 'greenhouse' | 'shed' | 'house'
  | 'stairs' | 'street' | 'neighbor' | 'disabled'
export type PlantKind = 'flower' | 'tree' | 'shrub' | 'vegetable' | 'fruit' | 'herb' | 'grass' | 'fungus' | 'structure'
export type TaskKind =
  | 'watering' | 'fertilizing' | 'pruning' | 'weeding' | 'spraying' | 'sowing' | 'planting' | 'harvesting'
  | 'protecting' | 'other'

export interface User { id: string; email: string; name: string | null }
/** The key for the user's AI agents; `key` is null when the server can no longer show it. */
export interface AgentKey { key: string | null; created_at: string; last_used_at: string | null }
/** A chat, such as Claude, that the user let into their gardens. */
export interface Connection { id: string; name: string; connected_at: string; last_used_at: string | null }
/** `viewer`: through the public link, without an account. */
export type GardenRole = 'owner' | 'member' | 'viewer'
/** A copy of a garden for its owner: text files, and where to get the pictures from. */
export interface Export { exported_at: string; files: { name: string; content: string }[]; pictures: { name: string; path: string }[] }
export interface GardenSummary { id: string; name: string; role: GardenRole; owner_name: string | null; areas: number; plants: number }
export interface CellPosition { row: number; col: number }
export interface Cell extends CellPosition { zone: Zone }
export interface NewArea { name: string; width: number; height: number }
export interface Area extends NewArea { id: string; zones: Cell[] }
export interface NewSection { number: number; name: string | null }
/** A numbered part of the garden: any square metres of its areas, whatever covers them. */
export interface Section extends NewSection { id: string; places: { area_id: string; cells: CellPosition[] }[] }
export interface NewSpecies { name: string; emoji: string; kind: PlantKind; notes: string | null }
/** `archived_at`: when it was put in the archive, if it was. `section_ids`: those it was put in, besides those its plants stand in. `plant_counts`: how many plants grow in a section, where the user said so. */
export interface Species extends NewSpecies { id: string; archived_at: string | null; section_ids: string[]; plant_counts: { section_id: string; count: number }[] }
/** Position and spread are in metres from the area's top left corner. */
export interface NewPlant {
  area_id: string
  species_id: string
  x: number
  y: number
  spread: number
  planted_on: string | null
  notes: string | null
  /** How many plants the mark stands for, where the user said so. */
  plant_count: number | null
}
export interface Plant extends NewPlant { id: string; archived_at: string | null }
/** Where the garden is, for sunrise and the like. */
export interface Location { place: string; latitude: number; longitude: number; time_zone: string }
/** A town or village found by its name. */
export interface Place { name: string; region: string | null; country: string | null; latitude: number; longitude: number; time_zone: string }
export type MoonPhase = 'new_moon' | 'first_quarter' | 'full_moon' | 'last_quarter'
/** What tradition advises in the quarters of the moon, from the new moon on, and on the days of rest. */
export interface MoonAdvice { quarters: { icon: string; name: string; period: string; advice: string }[]; rest_day: string }
/** What the calendar reminds of on a day of every year; `month` is 1 to 12. */
export interface NewYearlyDate { month: number; day: number; name: string; icon: string; notes: string | null }
export interface YearlyDate extends NewYearlyDate { id: string }
export interface Garden {
  id: string
  name: string
  role: GardenRole
  location: Location | null
  /** The phases on whose days the garden rests. */
  rest_phases: MoonPhase[]
  moon_advice: MoonAdvice
  /** From January. */
  yearly_dates: YearlyDate[]
  /** In how many years before a crop the same species in the bed is pointed out; 0 for never. */
  crop_rest_years: number
  areas: Area[]
  /** By number. */
  sections: Section[]
  /** Also those in the archive. */
  species: Species[]
  /** Those on the plan. */
  plants: Plant[]
  archived_plants: Plant[]
}
export interface NewTask {
  kind: TaskKind
  notes: string | null
  area_id: string | null
  species_id: string | null
  plant_id: string | null
  due_on: string
  done_on: string | null
  repeat_days: number | null
  /** A reminder to check how this occurrence is going. */
  occurrence_id?: string | null
  /** A reminder of a preventive check of the plant. */
  problem_id?: string | null
  /** Work in a whole section. */
  section_id?: string | null
}
export interface Task extends NewTask { id: string }
export interface Sharing { public_token: string | null; members: { id: string; email: string }[] }
/** What to do in a month (1 to 12) of every year. `done`: those ticked off, each in its year. */
export interface MonthWorks { month: number; entries: MonthWork[] }
/** For the years from the first to the last one, but for those skipped; without the last one it comes back every year. */
export interface MonthWork { id: string; work: string; from_year: number; until_year: number | null; skipped: number[]; done: number[] }
/** Something to remember on a day, with photos: never something to do. */
export interface NewEvent {
  id?: string
  name: string
  day: string
  notes: string | null
  species_id: string | null
  plant_id: string | null
  /** The first of its kind in its season, compared with those of the same name in other years. */
  first_sign?: boolean
}
export interface GardenEvent extends NewEvent { id: string; first_sign: boolean }
/** A conclusion for the next season, drawn from that of `year`: about a plant, a species, an event or the whole garden. */
export interface NewSeasonNote {
  year: number
  text: string
  species_id?: string | null
  plant_id?: string | null
  event_id?: string | null
}
export interface SeasonNote extends Required<NewSeasonNote> { id: string }
/** A place where crops change from year to year, such as a raised bed. */
export interface Bed extends NewBed {
  id: string
  /** The latest year first, in a year in the order of the stages. */
  crops: Crop[]
}
export interface NewBed {
  area_id: string
  name: string
  /** Null: not marked on the plan yet. */
  place: Rect | null
}
/** On an area, in metres from its top left corner. */
export interface Rect { x: number; y: number; width: number; height: number }
export type Stage = 'before' | 'main' | 'after'
/** What grew in a bed in the season of `year`, or is planned there. */
export interface NewCrop {
  species_id: string
  year: number
  stage: Stage
  grown_from: string | null
  grown_to: string | null
  notes: string | null
  /** Entries of the calendar it is linked with. */
  task_ids: string[]
  event_ids: string[]
}
export interface Crop extends NewCrop { id: string; bed_id: string }
/** The weather of a past day; null is not known, which is not 0. */
export interface WeatherDay {
  day: string
  temp_min: number | null
  temp_max: number | null
  precipitation: number | null
  /** In cm. */
  snow_depth: number | null
}

/** The weather of the same dates in one year. */
export interface WeatherPeriod {
  from: string
  to: string
  temp_min: number | null
  temp_max: number | null
  temp_mean: number | null
  precipitation: number | null
  frost_days: number | null
  snow_days: number | null
}

export interface Calendar {
  plantings: { date: string; species_id: string; plant_ids: string[] }[]
  tasks: Task[]
  overdue: Task[]
  upcoming: { date: string; task_id: string }[]
  events: GardenEvent[]
  /** Of its tasks and events, and those taken on its days. */
  photos: Photo[]
  health: HealthEvent[]
}

export type ProblemKind = 'pest' | 'disease' | 'other'
export type Diagnosis = 'undetermined' | 'suspected' | 'confirmed'
export type Severity = 'mild' | 'moderate' | 'severe'
export type CheckResult = 'improved' | 'unchanged' | 'worse' | 'resolved' | 'no_symptoms' | 'symptoms'
export type ProductCategory = 'fertilizer' | 'protection' | 'other'
export type OccurrenceStatus = 'active' | 'watched' | 'resolved'
export type TreatmentEffect = 'helped' | 'partly' | 'no_effect'
export interface NewProduct {
  name: string
  category: ProductCategory
  active_substance: string | null
  purpose: string | null
  amount: number | null
  unit: string | null
  expires_on: string | null
  opened_on: string | null
  used_up_on: string | null
  notes: string | null
}
/** A homemade one has its recipe, and `batches`: when it was made. */
export interface Product extends NewProduct {
  id: string
  homemade: boolean
  ingredients: string | null
  recipe: string | null
  preparation_time: string | null
  batches: { id: string; made_on: string; amount: number | null; unit: string | null; notes: string | null }[]
}
export interface NewProblem { name: string; kind: ProblemKind; notes: string | null }
export interface Problem extends NewProblem { id: string }
export interface NewTreatment {
  /** `null`: a product used without any problem, on what the next three say; nothing for the whole garden. */
  occurrence_id: string | null
  done_on: string
  method: string | null
  product_id: string | null
  dose: string | null
  notes: string | null
}
export interface Treatment extends NewTreatment { id: string; effect: TreatmentEffect | null; species_id: string | null; plant_id: string | null; section_id: string | null }
export interface CheckFindings { checked_on: string; result: CheckResult; severity: Severity | null; notes: string | null }
/** Of an occurrence, or a preventive one of a plant for a problem of past seasons. */
export interface NewCheck extends CheckFindings {
  occurrence_id?: string | null
  plant_id?: string | null
  problem_id?: string | null
  task_id?: string | null
}
export interface Check extends CheckFindings {
  id: string
  occurrence_id: string | null
  species_id: string | null
  plant_id: string | null
  problem_id: string | null
}
export interface NewOccurrence {
  plant_id: string
  problem_id: string | null
  diagnosis: Diagnosis
  noticed_on: string
  symptoms: string | null
  severity: Severity | null
}
/** A problem seen on one plant or in a section. `plant_id` is null once the plant is off the plan. Without a day, `noticed_year` and `noticed_month` tell what is known. */
export interface Occurrence extends Omit<NewOccurrence, 'plant_id' | 'noticed_on'> {
  id: string
  species_id: string | null
  plant_id: string | null
  section_id: string | null
  noticed_on: string | null
  noticed_year: number | null
  noticed_month: number | null
  status: OccurrenceStatus
  resolved_on: string | null
  treatments: Treatment[]
  checks: Check[]
}
/** A proposal to look at a plant before a problem of past seasons is back. */
export interface Forecast {
  plant_id: string
  problem_id: string
  season: number
  expected_on: string
  check_on: string
  based_on: { occurrence_id: string; noticed_on: string }[]
}
export type Season = 'spring' | 'summer' | 'autumn' | 'winter'
/** An animal seen in the garden, on given days or in `seasons` of any year; it has a name, a photo or both. `photo_id` is for `picture`. */
export interface Sighting { id: string; name: string | null; seen_from: string | null; seen_to: string | null; seasons: Season[]; photo_id: string | null }
export interface Photo {
  id: string
  species_id: string | null
  plant_id: string | null
  occurrence_id: string | null
  check_id: string | null
  product_id: string | null
  /** The task it was added to. */
  task_id: string | null
  /** The event it is in, instead of a task. */
  event_id: string | null
  /** Where it was taken; null for the whole garden. */
  section_id: string | null
  taken_on: string
  notes: string | null
  width: number
  height: number
}
/** What is in a photo; nothing for one of the garden in general. */
export type PhotoLinks = Partial<Pick<Photo, 'species_id' | 'plant_id' | 'occurrence_id' | 'check_id' | 'product_id' | 'task_id' | 'event_id' | 'section_id'>>
export interface Health {
  products: Product[]
  problems: Problem[]
  occurrences: Occurrence[]
  preventive_checks: Check[]
  /** Products used without any problem. */
  uses: Treatment[]
  forecasts: Forecast[]
  reminders: Task[]
  photos: Photo[]
}
export interface HealthEvent {
  date: string
  kind: 'noticed' | 'treatment' | 'check'
  occurrence_id: string | null
  species_id: string | null
  plant_id: string | null
  section_id: string | null
  problem_id: string | null
  problem: string | null
  diagnosis: Diagnosis | null
  treatment: string | null
  result: CheckResult | null
}

/** The most items the API takes in one batch. */
const MAX_BATCH = 1000

export const API_URL: string = import.meta.env.VITE_API_URL

/** Something the report form offers, with its label. */
export interface Choice { id: string; label: string }
export interface ReportOptions { issue_types: Choice[]; platforms: Choice[] }
export interface Report {
  key: string
  type: string
  status: string
  title: string
  description: string | null
  platform: string | null
  comment_count: number
  created_at: string
  updated_at: string
}
export interface CreatedReport extends Report { failed_files: string[] }
export interface ReportComment { id: string; author: string | null; body: string; created_at: string }

const TOKEN_KEY = 'garden.session'

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

let onSignedOut = () => {}
/** Called when the API no longer accepts the session. */
export function setOnSignedOut(callback: () => void) {
  onSignedOut = callback
}

export const session = {
  exists: () => localStorage.getItem(TOKEN_KEY) !== null,
  clear: () => localStorage.removeItem(TOKEN_KEY),
}

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await request(method, path, body)
  return (response.status === 204 ? undefined : await response.json()) as T
}

async function request(method: string, path: string, body?: unknown): Promise<Response> {
  const token = localStorage.getItem(TOKEN_KEY)
  const headers: Record<string, string> = {}
  if (token) headers.authorization = `Bearer ${token}`
  // For a form, the browser sets the content type itself, with the boundary.
  const form = body instanceof FormData
  if (body !== undefined && !form) headers['content-type'] = 'application/json'
  let response: Response
  try {
    response = await fetch(API_URL + path, { method, headers, body: body === undefined || form ? body : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'Brak połączenia z serwerem. Spróbuj ponownie za chwilę.')
  }
  if (response.ok) return response
  if (response.status === 401 && token) {
    session.clear()
    onSignedOut()
    throw new ApiError(401, 'Sesja wygasła. Zaloguj się ponownie.')
  }
  const error = await response.json().catch(() => null)
  throw new ApiError(response.status, messageFor(response.status, error?.message, error?.error))
}

/** What the API's conflicts mean to the user. */
const CONFLICTS: [string, string][] = [
  ['already exists', 'To już jest na liście.'],
  ["garden's owner", 'To adres właściciela ogrodu.'],
  ['beds reach outside', 'Część grządek znalazłaby się poza nowym wymiarem. Najpierw je przesuń.'],
  ['beds of this area', 'Grządki z tej części ogrodu mają historię upraw. Najpierw usuń te miejsca albo przenieś je do innej części.'],
  ['history of crops', 'Ta roślina jest w historii upraw, więc nie można jej usunąć z listy.'],
  ['outside the new size', 'Część roślin znalazłaby się poza nowym wymiarem. Najpierw je przesuń.'],
  ['plants of this species', 'Ta roślina jest na planie lub w archiwum, więc nie można jej usunąć z listy.'],
  ['archive the plants', 'Ta roślina jest na planie. Najpierw przenieś do archiwum wszystkie jej sztuki.'],
  ['plants from this area', 'W archiwum są rośliny z tej części ogrodu. Najpierw je przywróć albo usuń na zawsze.'],
  ['photos of this species', 'Ta roślina ma zdjęcia, więc nie można jej usunąć z listy.'],
  ['history of pests', 'Ta roślina ma historię szkodników lub chorób, więc nie można jej usunąć z listy.'],
  ['used in a treatment', 'Ten środek jest w historii zabiegów. Zamiast usuwać, oznacz go jako zużyty.'],
  ['in the history of a plant', 'Ten problem jest w historii roślin, więc nie można go usunąć z listy.'],
  ['already done', 'Ta praca jest już oznaczona jako zrobiona.'],
  ['another Google account', 'Ten adres e-mail należy już do innego konta Google.'],
  ['at most', 'Osiągnięto limit. Usuń coś, żeby dodać następne.'],
]

function messageFor(status: number, detail?: string, code?: string): string {
  if (code === 'unavailable') return 'Wyszukiwanie miejscowości chwilowo nie działa. Spróbuj ponownie za chwilę.'
  if (code === 'reports_unavailable') return 'Zgłoszenia są chwilowo niedostępne. Spróbuj ponownie za chwilę.'
  switch (status) {
    case 403: return 'Tylko właściciel ogrodu może to zrobić.'
    case 404: return 'Tego już nie ma. Odśwież stronę.'
    case 409: return CONFLICTS.find(([text]) => detail?.includes(text))?.[1] ?? 'Nie można tego teraz zrobić. Odśwież stronę.'
    case 429: return 'Za dużo zapytań naraz. Odczekaj chwilę.'
    case 422: return `Nie udało się przyjąć zgłoszenia: ${detail}`
    case 400: return `Nieprawidłowe dane: ${detail}`
    default: return 'Coś poszło nie tak po stronie serwera. Spróbuj ponownie.'
  }
}

export const api = {
  authConfig: () => call<{ google_client_id: string | null }>('GET', '/v1/auth/config'),
  async signIn(idToken: string): Promise<User> {
    const { session, user } = await call<{ session: { token: string }; user: User }>('POST', '/v1/auth/google', {
      id_token: idToken,
    })
    localStorage.setItem(TOKEN_KEY, session.token)
    return user
  },
  async signOut() {
    await call<void>('POST', '/v1/auth/sign-out').catch(() => {})
    session.clear()
  },
  me: () => call<User>('GET', '/v1/me'),
  connections: () => call<Connection[]>('GET', '/v1/me/connections'),
  disconnect: (id: string) => call<void>('DELETE', `/v1/me/connections/${id}`),
  agentKey: () => call<AgentKey>('GET', '/v1/me/agent-key'),
  resetAgentKey: () => call<AgentKey>('POST', '/v1/me/agent-key'),

  gardens: () => call<GardenSummary[]>('GET', '/v1/gardens'),
  createGarden: (body: { name: string; areas: NewArea[] }) => call<Garden>('POST', '/v1/gardens', body),
  garden: (id: string) => call<Garden>('GET', `/v1/gardens/${id}`),
  updateGarden: (id: string, body: Partial<Pick<Garden, 'name' | 'location' | 'rest_phases' | 'crop_rest_years'>>) =>
    call<void>('PATCH', `/v1/gardens/${id}`, body),
  places: (q: string) => call<Place[]>('GET', `/v1/places?q=${encodeURIComponent(q)}`),
  exportGarden: (id: string, photos: boolean) => call<Export>('GET', `/v1/gardens/${id}/export?photos=${photos}`),
  exported: async (path: string) => (await request('GET', path)).blob(),
  deleteGarden: (id: string) => call<void>('DELETE', `/v1/gardens/${id}`),

  reportOptions: () => call<ReportOptions>('GET', '/v1/reports/options'),
  reports: (query: { status?: 'open' | 'closed'; q?: string; limit?: number; offset?: number }) => {
    const params = new URLSearchParams()
    for (const [name, value] of Object.entries(query)) if (value !== undefined) params.set(name, String(value))
    return call<{ items: Report[]; next_offset: number | null }>('GET', `/v1/reports?${params}`)
  },
  sendReport: (form: FormData) => call<CreatedReport>('POST', '/v1/reports', form),
  reportComments: (key: string) => call<ReportComment[]>('GET', `/v1/reports/${encodeURIComponent(key)}/comments`),

  /** A garden seen through its public link. */
  public: (token: string) => {
    const base = `/v1/public/${encodeURIComponent(token)}`
    return {
      garden: () => call<Garden>('GET', base),
      calendar: (from: string, to: string) => call<Calendar>('GET', `${base}/calendar?from=${from}&to=${to}`),
    }
  },

  /** Everything inside one garden. */
  in: (garden: string) => {
    const base = `/v1/gardens/${garden}`
    return {
      createArea: (body: NewArea) => call<Area>('POST', `${base}/areas`, body),
      updateArea: (id: string, body: Partial<NewArea>) => call<void>('PATCH', `${base}/areas/${id}`, body),
      deleteArea: (id: string) => call<void>('DELETE', `${base}/areas/${id}`),
      paint: (id: string, zone: Zone | null, cells: CellPosition[]) =>
        call<void>('PUT', `${base}/areas/${id}/zones`, { zone, cells }),
      createSection: (body: NewSection & { id: string }) => call<Section>('POST', `${base}/sections`, body),
      updateSection: (id: string, body: NewSection) => call<Section>('PATCH', `${base}/sections/${id}`, body),
      deleteSection: (id: string) => call<void>('DELETE', `${base}/sections/${id}`),
      /** Puts square metres of an area in a section, or takes them out (null). */
      markSection: (area: string, section_id: string | null, cells: CellPosition[]) =>
        call<void>('PUT', `${base}/areas/${area}/sections`, { section_id, cells }),
      createSpecies: (body: NewSpecies) => call<Species>('POST', `${base}/species`, body),
      updateSpecies: (id: string, body: Partial<NewSpecies & Pick<Species, 'section_ids'> & { plant_counts: { section_id: string; count: number | null }[] }>) => call<Species>('PATCH', `${base}/species/${id}`, body),
      deleteSpecies: (id: string) => call<void>('DELETE', `${base}/species/${id}`),
      createPlant: (body: NewPlant) => call<Plant>('POST', `${base}/plants`, body),
      updatePlant: (id: string, body: Partial<NewPlant>) => call<Plant>('PATCH', `${base}/plants/${id}`, body),
      /** Puts plants in the archive, or back on the plan. */
      archivePlants: async (ids: string[], archived: boolean) => {
        for (let i = 0; i < ids.length; i += 1000) {
          await call<unknown>('POST', `${base}/plants/batch`, { update: ids.slice(i, i + 1000).map((id) => ({ id, archived })) })
        }
      },
      archiveSpecies: (id: string, archived: boolean) => call<Species>('PATCH', `${base}/species/${id}`, { archived }),
      deletePlant: (id: string) => call<void>('DELETE', `${base}/plants/${id}`),
      /** Brings back a deleted plant, with its photos and tasks. */
      restorePlant: (id: string) => call<void>('POST', `${base}/trash/${id}/restore`),
      sharing: () => call<Sharing>('GET', `${base}/sharing`),
      openLink: () => call<unknown>('PUT', `${base}/public-link`),
      closeLink: () => call<void>('DELETE', `${base}/public-link`),
      invite: (email: string) => call<unknown>('POST', `${base}/members`, { email }),
      removeMember: (id: string) => call<void>('DELETE', `${base}/members/${id}`),
      leave: () => call<void>('POST', `${base}/leave`),
      calendar: (from: string, to: string) => call<Calendar>('GET', `${base}/calendar?from=${from}&to=${to}`),
      /** The work done about one plant, or about all plants of a species. */
      done: (about: { plant_id: string } | { species_id: string }) =>
        call<Task[]>('GET', `${base}/tasks?open=false&${new URLSearchParams(about)}`),
      /** The work done on a day, whenever it was due. */
      doneOn: (day: string) => call<Task[]>('GET', `${base}/tasks?open=false&from=${day}&to=${day}`),
      events: () => call<GardenEvent[]>('GET', `${base}/events`),
      createEvent: (body: NewEvent) => call<GardenEvent>('POST', `${base}/events`, body),
      updateEvent: (id: string, body: NewEvent) => call<GardenEvent>('PATCH', `${base}/events/${id}`, body),
      deleteEvent: (id: string) => call<void>('DELETE', `${base}/events/${id}`),
      createYearlyDate: (body: NewYearlyDate) => call<YearlyDate>('POST', `${base}/yearly-dates`, body),
      updateYearlyDate: (id: string, body: NewYearlyDate) => call<YearlyDate>('PATCH', `${base}/yearly-dates/${id}`, body),
      deleteYearlyDate: (id: string) => call<void>('DELETE', `${base}/yearly-dates/${id}`),
      beds: () => call<Bed[]>('GET', `${base}/beds`),
      createBed: (body: NewBed & { id: string }) => call<Bed>('POST', `${base}/beds`, body),
      updateBed: (id: string, body: Partial<NewBed>) => call<Bed>('PATCH', `${base}/beds/${id}`, body),
      deleteBed: (id: string) => call<void>('DELETE', `${base}/beds/${id}`),
      createCrop: (bed: string, body: NewCrop & { id: string }) => call<Crop>('POST', `${base}/beds/${bed}/crops`, body),
      updateCrop: (id: string, body: Partial<NewCrop>) => call<Crop>('PATCH', `${base}/crops/${id}`, body),
      deleteCrop: (id: string) => call<void>('DELETE', `${base}/crops/${id}`),
      /** Of any time, done or not. */
      tasks: () => call<Task[]>('GET', `${base}/tasks`),
      seasonNotes: () => call<SeasonNote[]>('GET', `${base}/season-notes`),
      createSeasonNote: (body: NewSeasonNote) => call<SeasonNote>('POST', `${base}/season-notes`, body),
      updateSeasonNote: (id: string, body: Partial<Pick<SeasonNote, 'year' | 'text'>>) => call<SeasonNote>('PATCH', `${base}/season-notes/${id}`, body),
      deleteSeasonNote: (id: string) => call<void>('DELETE', `${base}/season-notes/${id}`),
      createTask: (body: NewTask) => call<Task>('POST', `${base}/tasks`, body),
      updateTask: (id: string, body: Partial<Pick<Task, 'kind' | 'due_on' | 'notes' | 'repeat_days'>>) =>
        call<Task>('PATCH', `${base}/tasks/${id}`, body),
      completeTask: (id: string, doneOn: string) => call<unknown>('POST', `${base}/tasks/${id}/complete`, { done_on: doneOn }),
      reopenTask: (id: string) => call<Task>('POST', `${base}/tasks/${id}/reopen`),
      deleteTask: (id: string) => call<void>('DELETE', `${base}/tasks/${id}`),
      health: () => call<Health>('GET', `${base}/health`),
      createProduct: (body: NewProduct) => call<Product>('POST', `${base}/products`, body),
      updateProduct: (id: string, body: Partial<NewProduct>) => call<Product>('PATCH', `${base}/products/${id}`, body),
      deleteProduct: (id: string) => call<void>('DELETE', `${base}/products/${id}`),
      createProblem: (body: NewProblem) => call<Problem>('POST', `${base}/problems`, body),
      updateProblem: (id: string, body: NewProblem) => call<Problem>('PATCH', `${base}/problems/${id}`, body),
      deleteProblem: (id: string) => call<void>('DELETE', `${base}/problems/${id}`),
      createOccurrence: (body: NewOccurrence) => call<Occurrence>('POST', `${base}/occurrences`, body),
      updateOccurrence: (id: string, body: Partial<NewOccurrence & Pick<Occurrence, 'status'>>) => call<Occurrence>('PATCH', `${base}/occurrences/${id}`, body),
      deleteOccurrence: (id: string) => call<void>('DELETE', `${base}/occurrences/${id}`),
      createTreatment: (body: NewTreatment) => call<Treatment>('POST', `${base}/treatments`, body),
      updateTreatment: (id: string, body: Omit<NewTreatment, 'occurrence_id'>) => call<Treatment>('PATCH', `${base}/treatments/${id}`, body),
      deleteTreatment: (id: string) => call<void>('DELETE', `${base}/treatments/${id}`),
      createCheck: (body: NewCheck) => call<Check>('POST', `${base}/checks`, body),
      updateCheck: (id: string, body: CheckFindings) => call<Check>('PATCH', `${base}/checks/${id}`, body),
      deleteCheck: (id: string) => call<void>('DELETE', `${base}/checks/${id}`),
      acceptForecast: (f: Pick<Forecast, 'plant_id' | 'problem_id' | 'season' | 'check_on'>) => call<Task>('POST', `${base}/forecasts/accept`, f),
      rejectForecast: (f: Pick<Forecast, 'plant_id' | 'problem_id' | 'season'>) => call<void>('POST', `${base}/forecasts/reject`, f),
      months: () => call<MonthWorks[]>('GET', `${base}/months`),
      addMonthWork: (month: number, body: { work: string; year: number; yearly: boolean }) => call<MonthWorks>('POST', `${base}/months/${month}/works`, body),
      updateMonthWork: (month: number, id: string, body: { work: string; yearly: boolean }) => call<MonthWorks>('PATCH', `${base}/months/${month}/works/${id}`, body),
      deleteMonthWork: (month: number, id: string, years: 'one' | 'following' | 'all', year: number) =>
        call<MonthWorks>('DELETE', `${base}/months/${month}/works/${id}?years=${years}&year=${year}`),
      tickWork: (month: number, body: { year: number; id: string; done: boolean }) => call<MonthWorks>('PUT', `${base}/months/${month}/done`, body),
      sightings: () => call<Sighting[]>('GET', `${base}/sightings`),
      createSighting: async (body: Pick<Sighting, 'name'> & Partial<Pick<Sighting, 'seen_from' | 'seen_to' | 'seasons'>>, file: File | null) => {
        const form = new FormData()
        for (const [name, value] of Object.entries(body)) if (value) form.append(name, String(value))
        if (file) form.append('file', await shrink(file), file.name)
        return call<Sighting>('POST', `${base}/sightings`, form)
      },
      updateSighting: (id: string, body: Partial<Pick<Sighting, 'name' | 'seen_from' | 'seen_to' | 'seasons'>>) => call<Sighting>('PATCH', `${base}/sightings/${id}`, body),
      setSightingPhoto: async (id: string, file: File) => {
        const form = new FormData()
        form.append('file', await shrink(file), file.name)
        return call<Sighting>('PUT', `${base}/sightings/${id}/photo`, form)
      },
      deleteSightingPhoto: (id: string) => call<Sighting>('DELETE', `${base}/sightings/${id}/photo`),
      deleteSighting: (id: string) => call<void>('DELETE', `${base}/sightings/${id}`),
      /** `shows` says what is in the photo, e.g. `{ check_id }`. */
      addPhoto: async (file: File, takenOn: string, shows: PhotoLinks, notes: string | null = null) => {
        const form = new FormData()
        for (const [name, id] of Object.entries(shows)) if (id) form.append(name, id)
        form.append('taken_on', takenOn)
        if (notes) form.append('notes', notes)
        form.append('file', await shrink(file), file.name)
        return call<Photo>('POST', `${base}/photos`, form)
      },
      picture: async (id: string, size: 'small' | 'full') =>
        (await request('GET', `${base}/photos/${id}/image?size=${size}`)).blob(),
      photos: () => call<Photo[]>('GET', `${base}/photos?all=true`),
      weather: (from: string, to: string) => call<{ source: string; days: WeatherDay[] }>('GET', `${base}/weather?from=${from}&to=${to}`),
      weatherYears: (from: string, to: string, years: number) =>
        call<{ source: string; periods: WeatherPeriod[] }>('GET', `${base}/weather/years?from=${from}&to=${to}&years=${years}`),
      photosOfTask: (id: string) => call<Photo[]>('GET', `${base}/photos?task_id=${id}`),
      photosOfSection: (id: string) => call<Photo[]>('GET', `${base}/photos?section_id=${id}`),
      photosOfEvent: (id: string) => call<Photo[]>('GET', `${base}/photos?event_id=${id}`),
      updatePhoto: (id: string, body: Partial<Pick<Photo, 'taken_on' | 'notes' | 'plant_id' | 'species_id' | 'event_id' | 'section_id'>>) => call<Photo>('PATCH', `${base}/photos/${id}`, body),
      putPhotosInSection: async (ids: string[], section_id: string | null) => {
        for (let i = 0; i < ids.length; i += MAX_BATCH)
          await call<unknown>('POST', `${base}/photos/batch`, { update: ids.slice(i, i + MAX_BATCH).map((id) => ({ id, section_id })) })
      },
      deletePhoto: (id: string) => call<void>('DELETE', `${base}/photos/${id}`),
    }
  },
}
