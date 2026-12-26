import { useEffect, useState } from 'react'
import type { WeatherDay, WeatherPeriod } from './api'
import { addDays, dayAndMonth, longDay, monthGrid, monthOf, monthTitle } from './dates'
import { useGarden } from './garden'
import { Dialog, Field, Loading } from './ui'

const number = (n: number) => n.toLocaleString('pl', { maximumFractionDigits: 1 }).replace('-', '−')

/** What to say about a day; what isn't known is named, so that it isn't taken for none. */
export function describe({ temp_min, temp_max, precipitation, snow_depth }: Omit<WeatherDay, 'day'>): string[] {
  return [
    temp_min === null || temp_max === null ? 'brak danych o temperaturze' : `🌡️ od ${number(temp_min)} do ${number(temp_max)} °C`,
    temp_min !== null && temp_min < 0 ? '🥶 przymrozek' : '',
    precipitation === null ? 'brak danych o opadach' : precipitation === 0 ? 'bez opadów' : `🌧️ ${number(precipitation)} mm`,
    snow_depth === null ? 'brak danych o śniegu' : snow_depth >= 1 ? `❄️ śnieg ${number(snow_depth)} cm` : '',
  ].filter(Boolean)
}

/** What the weather was on a past `day`, and how the same time was in other years. */
export function DayWeather({ day }: { day: string }) {
  const { calls } = useGarden()
  const month = monthOf(day)
  const [found, setFound] = useState<{ month: string; days: WeatherDay[] | null } | null>(null)
  const [comparing, setComparing] = useState(false)
  // A month at once, so that going from day to day is quick.
  useEffect(() => {
    let current = true
    const days = monthGrid(month).filter((d) => monthOf(d) === month)
    calls.weather(days[0]!, days.at(-1)!).then(({ days }) => current && setFound({ month, days }), () => current && setFound({ month, days: null }))
    return () => {
      current = false
    }
  }, [calls, month])
  const known = found?.month === month ? found : null
  const weather = known?.days?.find((d) => d.day === day)
  return (
    <div className="weather">
      <p>{!known ? 'Wczytuję pogodę…' : !known.days ? 'Pogoda jest teraz niedostępna.' : weather ? describe(weather).join(' · ') : 'Brak danych o pogodzie tego dnia.'}</p>
      <button className="quiet" onClick={() => setComparing(true)}>Pogoda w innych latach</button>
      {comparing && <Dialog title="Pogoda w innych latach" onClose={() => setComparing(false)}><Years day={day} /></Dialog>}
    </div>
  )
}

const PERIODS = {
  month: { label: 'Cały miesiąc', range: (day: string) => {
    const days = monthGrid(monthOf(day)).filter((d) => monthOf(d) === monthOf(day))
    return [days[0]!, days.at(-1)!] as const
  } },
  week: { label: 'Tydzień, po trzy dni przed i po', range: (day: string) => [addDays(day, -3), addDays(day, 3)] as const },
  day: { label: 'Ten dzień', range: (day: string) => [day, day] as const },
}

function Years({ day }: { day: string }) {
  const { calls } = useGarden()
  const [period, setPeriod] = useState<keyof typeof PERIODS>('month')
  const [years, setYears] = useState(5)
  const [found, setFound] = useState<{ source: string; periods: WeatherPeriod[] } | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [from, to] = PERIODS[period].range(day)
  useEffect(() => {
    let current = true
    setFound(null)
    setError(null)
    calls.weatherYears(from, to, years).then((all) => current && setFound(all), (e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [calls, from, to, years])
  return (
    <>
      <div className="row">
        <Field label="Okres">
          <select value={period} onChange={(e) => setPeriod(e.target.value as keyof typeof PERIODS)}>
            {Object.entries(PERIODS).map(([id, { label }]) => <option key={id} value={id}>{label}</option>)}
          </select>
        </Field>
        <Field label="Ile lat">
          <select value={years} onChange={(e) => setYears(Number(e.target.value))}>{[3, 5, 10].map((n) => <option key={n}>{n}</option>)}</select>
        </Field>
      </div>
      <p>{period === 'month' ? monthTitle(monthOf(day)).split(' ')[0] : period === 'day' ? longDay(day).split(', ')[1] : `${dayAndMonth(from)} – ${dayAndMonth(to)}`}</p>
      {error ? <p className="hint" role="alert">{error}</p> : !found ? <Loading /> : (
          <table className="years">
            <thead><tr><th>Rok</th><th>Śred. <small>°C</small></th><th>Min. <small>°C</small></th><th>Maks. <small>°C</small></th><th>Opady <small>mm</small></th><th>Mróz <small>dni</small></th><th>Śnieg <small>dni</small></th></tr></thead>
            <tbody>
              {found.periods.map((p) => (
                <tr key={p.from}>
                  <th>{p.from.slice(0, 4)}{p.to.slice(5) !== to.slice(5) && period !== 'day' && <small>do {dayAndMonth(p.to)}</small>}</th>
                  {[p.temp_mean, p.temp_min, p.temp_max, p.precipitation, p.frost_days, p.snow_days].map((n, i) => <td key={i}>{n === null ? 'brak' : number(n)}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
      )}
      <p className="hint">Mróz to dni z temperaturą poniżej zera, śnieg to dni z pokrywą co najmniej 1 cm. „brak” znaczy, że nie ma danych. Pogoda jest wyliczona z pomiarów w okolicy, nie zmierzona w ogrodzie. Źródło: <a href="https://open-meteo.com/" target="_blank" rel="noreferrer">{found?.source ?? 'Open-Meteo.com'}</a>, CC BY 4.0.</p>
    </>
  )
}
