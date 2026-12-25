// The API's types and calls. Its full description: <API>/docs.

export type Zone =
  | 'grass' | 'foil' | 'gravel' | 'path' | 'patio' | 'flowerbed' | 'water' | 'greenhouse' | 'shed' | 'house'
  | 'stairs' | 'street' | 'neighbor' | 'disabled'
export type PlantKind = 'flower' | 'tree' | 'shrub' | 'vegetable' | 'fruit' | 'herb' | 'grass' | 'structure'
export type TaskKind =
  | 'watering' | 'fertilizing' | 'pruning' | 'weeding' | 'spraying' | 'sowing' | 'planting' | 'harvesting'
  | 'protecting' | 'other'

export interface User { id: string; email: string; name: string | null }
/** The key for the user's AI agents; `key` is null when the server can no longer show it. */
export interface AgentKey { key: string | null; created_at: string; last_used_at: string | null }
/** `viewer`: through the public link, without an account. */
export type GardenRole = 'owner' | 'member' | 'viewer'
export interface GardenSummary { id: string; name: string; role: GardenRole; owner_name: string | null; areas: number; plants: number }
export interface CellPosition { row: number; col: number }
export interface Cell extends CellPosition { zone: Zone }
export interface NewArea { name: string; width: number; height: number }
export interface Area extends NewArea { id: string; zones: Cell[] }
export interface NewSpecies { name: string; emoji: string; kind: PlantKind; notes: string | null }
export interface Species extends NewSpecies { id: string }
/** Position and spread are in metres from the area's top left corner. */
export interface NewPlant {
  area_id: string
  species_id: string
  x: number
  y: number
  spread: number
  planted_on: string | null
  notes: string | null
}
export interface Plant extends NewPlant { id: string }
/** Where the garden is, for sunrise and the like. */
export interface Location { place: string; latitude: number; longitude: number; time_zone: string }
/** A town or village found by its name. */
export interface Place { name: string; region: string | null; country: string | null; latitude: number; longitude: number; time_zone: string }
export type MoonPhase = 'new_moon' | 'first_quarter' | 'full_moon' | 'last_quarter'
export interface Garden {
  id: string
  name: string
  role: GardenRole
  location: Location | null
  /** The phases on whose days the garden rests. */
  rest_phases: MoonPhase[]
  areas: Area[]
  species: Species[]
  plants: Plant[]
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
}
export interface Task extends NewTask { id: string }
export interface Sharing { public_token: string | null; members: { id: string; email: string }[] }
export interface Calendar {
  plantings: { date: string; species_id: string; plant_ids: string[] }[]
  tasks: Task[]
  overdue: Task[]
  upcoming: { date: string; task_id: string }[]
}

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
  if (response.ok) return (response.status === 204 ? undefined : await response.json()) as T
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
  ['outside the new size', 'Część roślin znalazłaby się poza nowym wymiarem. Najpierw je przesuń.'],
  ['plants of this species', 'Ta roślina jest na planie, więc nie można jej usunąć z listy.'],
  ['photos of this species', 'Ta roślina ma zdjęcia, więc nie można jej usunąć z listy.'],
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
  agentKey: () => call<AgentKey>('GET', '/v1/me/agent-key'),
  resetAgentKey: () => call<AgentKey>('POST', '/v1/me/agent-key'),

  gardens: () => call<GardenSummary[]>('GET', '/v1/gardens'),
  createGarden: (body: { name: string; areas: NewArea[] }) => call<Garden>('POST', '/v1/gardens', body),
  garden: (id: string) => call<Garden>('GET', `/v1/gardens/${id}`),
  updateGarden: (id: string, body: Partial<Pick<Garden, 'name' | 'location' | 'rest_phases'>>) =>
    call<void>('PATCH', `/v1/gardens/${id}`, body),
  places: (q: string) => call<Place[]>('GET', `/v1/places?q=${encodeURIComponent(q)}`),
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
      createSpecies: (body: NewSpecies) => call<Species>('POST', `${base}/species`, body),
      updateSpecies: (id: string, body: Partial<NewSpecies>) => call<Species>('PATCH', `${base}/species/${id}`, body),
      deleteSpecies: (id: string) => call<void>('DELETE', `${base}/species/${id}`),
      createPlant: (body: NewPlant) => call<Plant>('POST', `${base}/plants`, body),
      updatePlant: (id: string, body: Partial<NewPlant>) => call<Plant>('PATCH', `${base}/plants/${id}`, body),
      deletePlant: (id: string) => call<void>('DELETE', `${base}/plants/${id}`),
      sharing: () => call<Sharing>('GET', `${base}/sharing`),
      openLink: () => call<unknown>('PUT', `${base}/public-link`),
      closeLink: () => call<void>('DELETE', `${base}/public-link`),
      invite: (email: string) => call<unknown>('POST', `${base}/members`, { email }),
      removeMember: (id: string) => call<void>('DELETE', `${base}/members/${id}`),
      leave: () => call<void>('POST', `${base}/leave`),
      calendar: (from: string, to: string) => call<Calendar>('GET', `${base}/calendar?from=${from}&to=${to}`),
      createTask: (body: NewTask) => call<Task>('POST', `${base}/tasks`, body),
      updateTask: (id: string, body: Partial<Pick<Task, 'kind' | 'due_on' | 'notes' | 'repeat_days'>>) =>
        call<Task>('PATCH', `${base}/tasks/${id}`, body),
      completeTask: (id: string, doneOn: string) => call<unknown>('POST', `${base}/tasks/${id}/complete`, { done_on: doneOn }),
      reopenTask: (id: string) => call<Task>('POST', `${base}/tasks/${id}/reopen`),
      deleteTask: (id: string) => call<void>('DELETE', `${base}/tasks/${id}`),
    }
  },
}
