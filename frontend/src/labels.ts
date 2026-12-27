import type { PlantKind, TaskKind, Zone } from './api'

export const ZONES: Record<Zone, { label: string; color: string }> = {
  grass: { label: 'Trawnik', color: '#a9c97a' },
  flowerbed: { label: 'Rabata', color: '#a9805f' },
  foil: { label: 'Folia', color: '#5d605c' },
  greenhouse: { label: 'Szklarnia', color: '#a8d3e2' },
  gravel: { label: 'Żwir', color: '#cbc7bc' },
  path: { label: 'Ścieżka', color: '#d3b795' },
  patio: { label: 'Taras', color: '#e4d8c6' },
  water: { label: 'Woda', color: '#69b3d6' },
  shed: { label: 'Szopa', color: '#7b8b93' },
  house: { label: 'Dom', color: '#b98270' },
  stairs: { label: 'Schody', color: '#dedbd3' },
  street: { label: 'Ulica', color: '#97a0a5' },
  neighbor: { label: 'Sąsiad', color: '#eccf9c' },
  disabled: { label: 'Wyłączone', color: '#eae7df' },
}

export const PLANT_KINDS: Record<PlantKind, { label: string; color: string }> = {
  flower: { label: 'Kwiat', color: '#d4568a' },
  tree: { label: 'Drzewo', color: '#2f7d43' },
  shrub: { label: 'Krzew', color: '#6d9a2f' },
  vegetable: { label: 'Warzywo', color: '#e07b28' },
  fruit: { label: 'Owoc', color: '#b8394a' },
  herb: { label: 'Zioło', color: '#7a5bb0' },
  grass: { label: 'Trawa', color: '#b59a2c' },
  fungus: { label: 'Grzyby', color: '#a0522d' },
  structure: { label: 'Obiekt', color: '#6f6a60' },
}

export const TASK_KINDS: Record<TaskKind, { label: string; icon: string }> = {
  watering: { label: 'Podlewanie', icon: '💧' },
  fertilizing: { label: 'Nawożenie', icon: '🧪' },
  pruning: { label: 'Przycinanie', icon: '✂️' },
  weeding: { label: 'Pielenie', icon: '🌿' },
  spraying: { label: 'Oprysk', icon: '🧴' },
  sowing: { label: 'Siew', icon: '🌰' },
  planting: { label: 'Sadzenie', icon: '🌱' },
  harvesting: { label: 'Zbiór', icon: '🧺' },
  protecting: { label: 'Osłona na zimę', icon: '❄️' },
  other: { label: 'Inne', icon: '🔧' },
}

export const keys = <K extends string>(record: Record<K, unknown>) => Object.keys(record) as K[]

const REPEATS: [number, string][] = [
  [1, 'codziennie'],
  [2, 'co 2 dni'],
  [3, 'co 3 dni'],
  [7, 'co tydzień'],
  [14, 'co 2 tygodnie'],
  [30, 'co 30 dni'],
  [90, 'co 3 miesiące'],
  [365, 'co rok'],
]
export const repeatLabel = (days: number) => REPEATS.find(([d]) => d === days)?.[1] ?? `co ${days} dni`
/** The choices for repeating, with the current one among them. */
export const repeatChoices = (current: number | null) => {
  const days = REPEATS.map(([d]) => d)
  return current === null || days.includes(current) ? days : [...days, current].sort((a, b) => a - b)
}

/** "1 roślina", "3 rośliny", "12 roślin". */
export function count(n: number, one: string, few: string, many: string): string {
  const [d, h] = [n % 10, n % 100]
  return `${n} ${n === 1 ? one : d >= 2 && d <= 4 && (h < 12 || h > 14) ? few : many}`
}
export const plantCount = (n: number) => count(n, 'roślina', 'rośliny', 'roślin')
/** Of marks on the plan, each of which may stand for more than one plant. */
export const markCount = (n: number) => count(n, 'znacznik', 'znaczniki', 'znaczników')
