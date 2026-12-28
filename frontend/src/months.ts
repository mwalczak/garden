import type { MonthWork, MonthWorks } from './api'

/** The works of a month (1 to 12) that are for a year. */
export const worksOf = (months: MonthWorks[], year: number, month: number): MonthWork[] =>
  months.find((m) => m.month === month)?.entries.filter((w) => w.from_year <= year && year <= (w.until_year ?? year) && !w.skipped.includes(year)) ?? []
