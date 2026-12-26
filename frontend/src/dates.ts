// Days are `YYYY-MM-DD` strings in the user's time zone, as in the API.

export function toDay(date: Date): string {
  const two = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`
}
export const today = () => toDay(new Date())

/** Noon, so that daylight saving changes never move the day. */
const parse = (day: string) => new Date(`${day}T12:00:00`)

export function addDays(day: string, days: number): string {
  const date = parse(day)
  date.setDate(date.getDate() + days)
  return toDay(date)
}

/** Those of every year that fall on a day. 29 February comes on the 28th in years without it. */
export function yearlyOn<D extends { month: number; day: number }>(dates: D[], day: string): D[] {
  const [month, number] = [Number(day.slice(5, 7)), Number(day.slice(8))]
  const last = addDays(day, 1).endsWith('-03-01')
  return dates.filter((d) => d.month === month && (d.day === number || (last && d.day > number)))
}

/** The same day of the year before; for 29 February, the last one of that month. */
export function yearBefore(day: string): string {
  const before = `${Number(day.slice(0, 4)) - 1}${day.slice(4)}`
  return day.endsWith('-02-29') ? `${before.slice(0, 8)}28` : before
}

export const monthOf = (day: string) => day.slice(0, 7)

export function addMonths(month: string, months: number): string {
  const date = parse(`${month}-01`)
  date.setMonth(date.getMonth() + months)
  return monthOf(toDay(date))
}

/** The days shown for a month: whole weeks, from Monday. */
export function monthGrid(month: string): string[] {
  const first = `${month}-01`
  const start = addDays(first, -((parse(first).getDay() + 6) % 7))
  const last = addDays(`${addMonths(month, 1)}-01`, -1)
  const days: string[] = []
  for (let day = start; day <= last || days.length % 7 !== 0; day = addDays(day, 1)) days.push(day)
  return days
}

const format = (options: Intl.DateTimeFormatOptions) => {
  const formatter = new Intl.DateTimeFormat('pl-PL', options)
  return (day: string) => formatter.format(parse(day))
}
export const longDay = format({ weekday: 'long', day: 'numeric', month: 'long' })
export const dayAndMonth = format({ day: 'numeric', month: 'long' })
export const fullDay = format({ day: 'numeric', month: 'long', year: 'numeric' })
const shortDay = format({ weekday: 'short', day: 'numeric', month: 'short' })
const monthYear = format({ month: 'long', year: 'numeric' })
export const monthTitle = (month: string) => monthYear(`${month}-01`)

export function relativeDay(day: string, now = today()): string {
  if (day === now) return 'dzisiaj'
  if (day === addDays(now, 1)) return 'jutro'
  if (day === addDays(now, -1)) return 'wczoraj'
  return day.slice(0, 4) === now.slice(0, 4) ? shortDay(day) : fullDay(day)
}
