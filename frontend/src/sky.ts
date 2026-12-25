// What the sky and folk tradition say about a day in the garden: the moon's phase and quarter, rest days, the "ice
// saints" of May, and when the sun and the moon rise and set. Only shown, never stored. The Android app has the same in
// `data/Sky.kt`; both are tested against `sky.test.json`.
//
// The positions follow Jean Meeus, "Astronomical Algorithms", chapters 12, 13, 25 and 47. Phases come out right to
// a minute, and rising and setting to a minute or two (they depend on the weather and the horizon anyway).
import type { Location, MoonPhase } from './api'

export interface Sign {
  icon: string
  name: string
  about: string
}
/** The moment and the clock it is shown on; `null`: it doesn't happen that day. */
export interface RiseAndSet { rise: string | null; set: string | null }
export interface Sky {
  /** The phase, with the local time of the change on the days of the main ones. */
  phase: { icon: string; name: string; short: string; time: string | null }
  /** A day of a phase the garden rests on. */
  rest: boolean
  /** The gardening quarter. */
  quarter: Sign
  saint: Sign | null
}

/** Which kind of plant a quarter favours, from the new moon on. */
const QUARTERS = [
  {
    icon: '🍃',
    name: 'Liść',
    when: 'Od nowiu do pierwszej kwadry.',
    advice: 'Tradycyjnie czas na siew i sadzenie roślin liściowych: sałaty, szpinaku, kapusty i ziół.',
  },
  {
    icon: '🍎',
    name: 'Owoc',
    when: 'Od pierwszej kwadry do pełni.',
    advice: 'Tradycyjnie czas na siew i sadzenie roślin owocujących: pomidorów, ogórków, papryki, fasoli i grochu.',
  },
  {
    icon: '🥕',
    name: 'Korzeń',
    when: 'Od pełni do ostatniej kwadry.',
    advice: 'Tradycyjnie czas na rośliny korzeniowe i cebulowe oraz sadzenie bylin, krzewów i drzew.',
  },
  {
    icon: '🪏',
    name: 'Uprawa',
    when: 'Od ostatniej kwadry do nowiu.',
    advice: 'Tradycyjnie bez siewu i sadzenia: czas na pielenie, spulchnianie ziemi, kompost i przycinanie.',
  },
]
/** The main phases, each of which begins a quarter, and the ones between them. */
export const MAIN_PHASES: { id: MoonPhase; icon: string; name: string; short: string }[] = [
  { id: 'new_moon', icon: '🌑', name: 'Nów', short: 'Nów' },
  { id: 'first_quarter', icon: '🌓', name: 'Pierwsza kwadra', short: 'I kwadra' },
  { id: 'full_moon', icon: '🌕', name: 'Pełnia', short: 'Pełnia' },
  { id: 'last_quarter', icon: '🌗', name: 'Ostatnia kwadra', short: 'Ost. kwadra' },
]
const BETWEEN = [
  { icon: '🌒', name: 'Przybywający sierp', short: 'Przybywa' },
  { icon: '🌔', name: 'Przybywający garbaty', short: 'Przybywa' },
  { icon: '🌖', name: 'Ubywający garbaty', short: 'Ubywa' },
  { icon: '🌘', name: 'Ubywający sierp', short: 'Ubywa' },
]
export const REST_DAY = 'Dzień odpoczynku według kalendarza księżycowego – odłóż siew i sadzenie'

const COLD_DAYS = 'Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.'
const ICE_SAINTS: Record<string, Sign> = {
  '05-12': { icon: '❄️', name: 'Pankracy', about: COLD_DAYS },
  '05-13': { icon: '❄️', name: 'Serwacy', about: COLD_DAYS },
  '05-14': { icon: '❄️', name: 'Bonifacy', about: COLD_DAYS },
  '05-15': { icon: '❄️', name: 'Zimna Zośka', about: 'Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki.' },
}

/** A day (`YYYY-MM-DD`) in the garden's time zone, or the device's when nobody said where the garden is. */
export function skyOf(day: string, location: Location | null, restPhases: MoonPhase[]): Sky {
  const [start, end] = bounds(day, location)
  const before = Math.floor(elongation(start) / 90)
  // The day on which a quarter begins already belongs to it.
  const now = Math.floor(elongation(end) / 90)
  const main = now === before ? null : MAIN_PHASES[now]!
  const rest = main !== null && restPhases.includes(main.id)
  const { icon, name, when, advice } = QUARTERS[now]!
  const change = main && crossing(start, end, (time) => ((elongation(time) - now * 90 + 540) % 360) - 180)
  return {
    phase: main ? { icon: main.icon, name: main.name, short: main.short, time: change === null ? null : clock(change, end, location) } : { ...BETWEEN[now]!, time: null },
    rest,
    quarter: { icon, name, about: rest ? when : `${when} ${advice}` },
    saint: ICE_SAINTS[day.slice(5)] ?? null,
  }
}

export function sunTimes(day: string, location: Location): RiseAndSet {
  return riseAndSet(day, location, (time) => altitude(sun(time), time, location) + 0.833)
}

export function moonTimes(day: string, location: Location): RiseAndSet {
  return riseAndSet(day, location, (time) => {
    const at = moon(time)
    // Seen from the ground rather than the centre of the earth, and bent by the air.
    return altitude(at, time, location) - 0.7275 * at.parallax + 0.5667
  })
}

function riseAndSet(day: string, location: Location, height: (time: number) => number): RiseAndSet {
  const [start, end] = bounds(day, location)
  const found: RiseAndSet = { rise: null, set: null }
  for (let from = start; from < end; from += STEP) {
    const to = Math.min(from + STEP, end)
    const rising = height(from) < 0
    if (rising === height(to) < 0) continue
    const time = crossing(from, to, rising ? height : (t) => -height(t))
    found[rising ? 'rise' : 'set'] ??= clock(time, end, location)
  }
  return found
}
const STEP = 20 * 60_000

/** When a function that rises through zero between two moments does so, to a second. */
function crossing(from: number, to: number, height: (time: number) => number): number {
  while (to - from > 1000) {
    const middle = (from + to) / 2
    if (height(middle) < 0) from = middle
    else to = middle
  }
  return to
}

// ---- Days and clocks

/** The first moment of a day and of the next one. */
function bounds(day: string, location: Location | null): [number, number] {
  const next = new Date(`${day}T12:00:00Z`)
  next.setUTCDate(next.getUTCDate() + 1)
  return [midnight(day, location), midnight(next.toISOString().slice(0, 10), location)]
}

function midnight(day: string, location: Location | null): number {
  const zone = clockIn(location)
  if (!zone) return new Date(`${day}T00:00:00`).getTime()
  const utc = Date.parse(`${day}T00:00:00Z`)
  const ahead = (time: number) => Date.parse(`${zone.format(time).replace(' ', 'T')}Z`) - time
  // Again, in case the clocks change in between.
  return utc - ahead(utc - ahead(utc))
}

/** Rounded to a minute, but never to the next day. */
function clock(time: number, end: number, location: Location | null): string {
  const shown = Math.min(Math.round(time / 60_000) * 60_000, end - 60_000)
  const zone = clockIn(location)
  if (zone) return zone.format(shown).slice(11, 16)
  const date = new Date(shown)
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

const clocks = new Map<string, Intl.DateTimeFormat | null>()
/** Writes times of the garden's zone as `2026-05-01 14:30:00`. A zone this browser doesn't know: the device's. */
function clockIn(location: Location | null): Intl.DateTimeFormat | null {
  if (!location) return null
  let found = clocks.get(location.time_zone)
  if (found === undefined) {
    try {
      found = new Intl.DateTimeFormat('sv-SE', { timeZone: location.time_zone, dateStyle: 'short', timeStyle: 'medium' })
    } catch {
      found = null
    }
    clocks.set(location.time_zone, found)
  }
  return found
}

// ---- Where the sun and the moon are. Times are in milliseconds, angles in degrees.

const sin = (degrees: number) => Math.sin((degrees * Math.PI) / 180)
const cos = (degrees: number) => Math.cos((degrees * Math.PI) / 180)
const asin = (x: number) => (Math.asin(x) * 180) / Math.PI

interface Position { longitude: number; latitude: number }

/** Centuries since 2000. Astronomical time runs about 70 seconds ahead of the clock in these decades. */
const centuries = (time: number) => (time / 86_400_000 + 2440587.5 + 70 / 86_400 - 2451545) / 36525

function sun(time: number): Position {
  const t = centuries(time)
  const m = 357.5291092 + 35999.0502909 * t
  const centre = (1.914602 - 0.004817 * t) * sin(m) + (0.019993 - 0.000101 * t) * sin(2 * m) + 0.000289 * sin(3 * m)
  return { longitude: 280.46646 + 36000.76983 * t + 0.0003032 * t * t + centre - 0.00569, latitude: 0 }
}

/**
 * Multiples of D, M, M' and F, then millionths of a degree of longitude, and thousandths of a kilometre of distance
 * where they matter.
 */
const MOON_LONGITUDE = [
  [0, 0, 1, 0, 6288774, -20905355], [2, 0, -1, 0, 1274027, -3699111], [2, 0, 0, 0, 658314, -2955968],
  [0, 0, 2, 0, 213618, -569925], [0, 1, 0, 0, -185116, 48888], [0, 0, 0, 2, -114332, -3149],
  [2, 0, -2, 0, 58793, 246158], [2, -1, -1, 0, 57066, -152138], [2, 0, 1, 0, 53322, -170733],
  [2, -1, 0, 0, 45758, -204586], [0, 1, -1, 0, -40923, -129620], [1, 0, 0, 0, -34720, 108743],
  [0, 1, 1, 0, -30383, 104755], [2, 0, 0, -2, 15327, 10321], [0, 0, 1, 2, -12528, 0], [0, 0, 1, -2, 10980, 79661],
  [4, 0, -1, 0, 10675, -34782], [0, 0, 3, 0, 10034, -23210], [4, 0, -2, 0, 8548, -21636], [2, 1, -1, 0, -7888, 24208],
  [2, 1, 0, 0, -6766, 30824], [1, 0, -1, 0, -5163, 0], [1, 1, 0, 0, 4987, 0], [2, -1, 1, 0, 4036, 0],
  [2, 0, 2, 0, 3994, 0], [4, 0, 0, 0, 3861, 0], [2, 0, -3, 0, 3665, 0], [0, 1, -2, 0, -2689, 0],
  [2, 0, -1, 2, -2602, 0], [2, -1, -2, 0, 2390, 0], [1, 0, 1, 0, -2348, 0], [2, -2, 0, 0, 2236, 0],
  [0, 1, 2, 0, -2120, 0], [0, 2, 0, 0, -2069, 0], [2, -2, -1, 0, 2048, 0], [2, 0, 1, -2, -1773, 0],
  [2, 0, 0, 2, -1595, 0], [4, -1, -1, 0, 1215, 0], [0, 0, 2, 2, -1110, 0], [3, 0, -1, 0, -892, 0],
  [2, 1, 1, 0, -810, 0], [4, -1, -2, 0, 759, 0], [0, 2, -1, 0, -713, 0], [2, 2, -1, 0, -700, 0],
  [2, 1, -2, 0, 691, 0], [2, -1, 0, -2, 596, 0], [4, 0, 1, 0, 549, 0], [0, 0, 4, 0, 537, 0], [4, -1, 0, 0, 520, 0],
  [1, 0, -2, 0, -487, 0],
] as const
/** The same multiples, then millionths of a degree of latitude. */
const MOON_LATITUDE = [
  [0, 0, 0, 1, 5128122], [0, 0, 1, 1, 280602], [0, 0, 1, -1, 277693], [2, 0, 0, -1, 173237], [2, 0, -1, 1, 55413],
  [2, 0, -1, -1, 46271], [2, 0, 0, 1, 32573], [0, 0, 2, 1, 17198], [2, 0, 1, -1, 9266], [0, 0, 2, -1, 8822],
  [2, -1, 0, -1, 8216], [2, 0, -2, -1, 4324], [2, 0, 1, 1, 4200],
] as const

function moon(time: number): Position & { parallax: number } {
  const t = centuries(time)
  const mean = 218.3164477 + 481267.88123421 * t - 0.0015786 * t * t
  const d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t * t
  const m = 357.5291092 + 35999.0502909 * t - 0.0001536 * t * t
  const n = 134.9633964 + 477198.8675055 * t + 0.0087414 * t * t
  const f = 93.272095 + 483202.0175233 * t - 0.0036539 * t * t
  // The earth's orbit is slowly getting rounder.
  const round = 1 - 0.002516 * t
  let longitude = 3958 * sin(119.75 + 131.849 * t) + 1962 * sin(mean - f) + 318 * sin(53.09 + 479264.29 * t)
  let distance = 385000.56
  for (const [a, b, c, e, size, far] of MOON_LONGITUDE) {
    const angle = a * d + b * m + c * n + e * f
    longitude += size * round ** Math.abs(b) * sin(angle)
    if (far) distance += (far / 1000) * cos(angle)
  }
  let latitude = 0
  for (const [a, b, c, e, size] of MOON_LATITUDE) latitude += size * sin(a * d + b * m + c * n + e * f)
  return { longitude: mean + longitude / 1e6, latitude: latitude / 1e6, parallax: asin(6378.14 / distance) }
}

/** How far the moon is ahead of the sun, from 0 (new moon) to 360. */
export function elongation(time: number): number {
  const ahead = moon(time).longitude - sun(time).longitude
  return ((ahead % 360) + 360) % 360
}

/** How high it stands above the horizon, seen from the centre of the earth. */
function altitude(at: Position, time: number, location: Location): number {
  const t = centuries(time)
  const tilt = 23.4392911 - 0.0130042 * t
  const declination = asin(sin(at.latitude) * cos(tilt) + cos(at.latitude) * sin(tilt) * sin(at.longitude))
  const ascension = (Math.atan2(sin(at.longitude) * cos(tilt) - (sin(at.latitude) / cos(at.latitude)) * sin(tilt), cos(at.longitude)) * 180) / Math.PI
  const turned = 280.46061837 + 360.98564736629 * (time / 86_400_000 + 2440587.5 - 2451545)
  const { latitude, longitude } = location
  return asin(sin(latitude) * sin(declination) + cos(latitude) * cos(declination) * cos(turned + longitude - ascension))
}

// ---- Emoji

/** The shovel came with Unicode 16 (2024), so many devices can't draw it yet and get an older tool. */
export const drawable = (icon: string) => (icon === '🪏' && !drawsShovel() ? '⛏️' : icon)

let shovel: boolean | undefined
/** An emoji the device has is drawn in colour; the box shown instead of a missing one is black. */
function drawsShovel(): boolean {
  if (shovel !== undefined) return shovel
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 24
  const context = canvas.getContext('2d')
  if (!context) return (shovel = false)
  context.font = '18px sans-serif'
  context.textBaseline = 'top'
  context.fillText('🪏', 0, 2)
  const { data } = context.getImageData(0, 0, 24, 24)
  shovel = false
  for (let i = 0; i < data.length; i += 4) {
    if (data[i + 3]! > 100 && Math.abs(data[i]! - data[i + 2]!) > 24) shovel = true
  }
  return shovel
}
