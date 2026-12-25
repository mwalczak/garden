import type { Choice } from './api'

/** As the API allows. */
export const MAX_FILES = 3
const MAX_FILE_MB = 50

const STATUSES: Record<string, string> = {
  reported: 'Zgłoszone',
  accepted: 'Przyjęte',
  in_progress: 'W trakcie',
  in_review: 'W weryfikacji',
  waiting_for_release: 'Czeka na wydanie',
  done: 'Zrobione',
  wont_fix: 'Nie będzie zmieniane',
  duplicate: 'Duplikat',
}
/** The tracker may add statuses, which are shown as they are. */
export const statusLabel = (status: string) => STATUSES[status] ?? status

const PLACEHOLDERS: Record<string, string> = {
  bug: 'Co się stało i czego się spodziewasz? Na telefonie czy na komputerze?',
  idea: 'Co by się przydało i do czego?',
}
export const placeholderFor = (type: string) => PLACEHOLDERS[type] ?? 'Opisz, o co chodzi.'

/** The platform to start with: the one asked for in the address (by the Android app), or else this web app. */
export function choosePlatform(platforms: Choice[], asked: string | null): string | null {
  const offered = (id: string | null) => platforms.some((p) => p.id === id)
  return offered(asked) ? asked : offered('web') ? 'web' : (platforms[0]?.id ?? null)
}

/** Adds the picked files that can be sent, and says what is wrong with the others. */
export function addFiles<F extends Pick<File, 'name' | 'type' | 'size'>>(files: F[], picked: F[]) {
  const all = [...files]
  const problems: string[] = []
  for (const file of picked) {
    if (!/^(image|video)\//.test(file.type)) problems.push(`${file.name}: dodaj zdjęcie albo nagranie.`)
    else if (file.size > MAX_FILE_MB * 1024 * 1024) problems.push(`${file.name}: plik może mieć najwyżej ${MAX_FILE_MB} MB.`)
    else if (all.length >= MAX_FILES) problems.push(`${file.name}: można dodać najwyżej ${MAX_FILES} pliki.`)
    else all.push(file)
  }
  return { files: all, problems }
}
