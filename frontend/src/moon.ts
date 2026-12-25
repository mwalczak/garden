// What the sky and folk tradition say about a day in the garden: the moon's quarter and the "ice saints" of May.
// Only shown, never stored. The Android app has the same in `data/Moon.kt`.

export interface DaySign {
  icon: string
  name: string
  about: string
}

/** Which kind of plant a quarter favours, from the new moon on. */
const QUARTERS: DaySign[] = [
  {
    icon: '🍃',
    name: 'Liść',
    about: 'Od nowiu do pierwszej kwadry. Tradycyjnie czas na siew i sadzenie roślin liściowych: sałaty, szpinaku, kapusty i ziół.',
  },
  {
    icon: '🍎',
    name: 'Owoc',
    about: 'Od pierwszej kwadry do pełni. Tradycyjnie czas na siew i sadzenie roślin owocujących: pomidorów, ogórków, papryki, fasoli i grochu.',
  },
  {
    icon: '🥕',
    name: 'Korzeń',
    about: 'Od pełni do ostatniej kwadry. Tradycyjnie czas na rośliny korzeniowe i cebulowe oraz sadzenie bylin, krzewów i drzew.',
  },
  {
    icon: '🪏',
    name: 'Uprawa',
    about: 'Od ostatniej kwadry do nowiu. Tradycyjnie bez siewu i sadzenia: czas na pielenie, spulchnianie ziemi, kompost i przycinanie.',
  },
]

const ICE_SAINTS: Record<string, string> = {
  '05-12': 'Pankracy',
  '05-13': 'Serwacy',
  '05-14': 'Bonifacy',
  '05-15': 'Zimna Zośka',
}

/** The largest periodic terms of the moon's longitude: multiples of D, M, M' and F, and millionths of a degree. */
const MOON_TERMS = [
  [0, 0, 1, 0, 6288774], [2, 0, -1, 0, 1274027], [2, 0, 0, 0, 658314], [0, 0, 2, 0, 213618], [0, 1, 0, 0, -185116],
  [0, 0, 0, 2, -114332], [2, 0, -2, 0, 58793], [2, -1, -1, 0, 57066], [2, 0, 1, 0, 53322], [2, -1, 0, 0, 45758],
  [0, 1, -1, 0, -40923], [1, 0, 0, 0, -34720], [0, 1, 1, 0, -30383], [2, 0, 0, -2, 15327], [0, 0, 1, 2, -12528],
  [0, 0, 1, -2, 10980], [4, 0, -1, 0, 10675], [0, 0, 3, 0, 10034], [4, 0, -2, 0, 8548], [2, 1, -1, 0, -7888],
  [2, 1, 0, 0, -6766], [1, 0, -1, 0, -5163], [1, 1, 0, 0, 4987], [2, -1, 1, 0, 4036],
] as const

/**
 * How far the moon is ahead of the sun, in degrees from 0 (new moon) to 360. After Jean Meeus, "Astronomical
 * Algorithms", chapters 25 and 47; the quarters come out right to a few minutes.
 */
export function elongation(time: Date): number {
  const sin = (degrees: number) => Math.sin((degrees * Math.PI) / 180)
  // Astronomical time runs about 70 seconds ahead of the clock in these decades.
  const t = (time.getTime() / 86_400_000 + 2440587.5 + 70 / 86_400 - 2451545) / 36525
  const d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t * t
  const sun = 357.5291092 + 35999.0502909 * t - 0.0001536 * t * t
  const moon = 134.9633964 + 477198.8675055 * t + 0.0087414 * t * t
  const f = 93.272095 + 483202.0175233 * t - 0.0036539 * t * t
  let ahead = d + 0.0057 - 1.914602 * sin(sun) - 0.019993 * sin(2 * sun) - 0.000289 * sin(3 * sun)
  for (const [a, b, c, e, size] of MOON_TERMS) ahead += (size / 1e6) * sin(a * d + b * sun + c * moon + e * f)
  return ((ahead % 360) + 360) % 360
}

/** The quarter of a day, from 0 (after the new moon) to 3. The day on which a quarter begins already belongs to it. */
export function quarterOf(day: string): number {
  const midnight = new Date(`${day}T00:00:00`)
  midnight.setDate(midnight.getDate() + 1)
  return Math.floor(elongation(midnight) / 90)
}

/** The day's moon quarter, and the ice saint if it has one. */
export function daySigns(day: string): DaySign[] {
  const signs = [QUARTERS[quarterOf(day)]!]
  const saint = ICE_SAINTS[day.slice(5)]
  if (saint) {
    const about = saint === 'Zimna Zośka'
      ? 'Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki.'
      : 'Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.'
    signs.push({ icon: '❄️', name: saint, about })
  }
  return signs
}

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
