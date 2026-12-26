import { type PointerEvent, useRef, useState } from 'react'
import type { Photo } from './api'
import { fullDay } from './dates'
import { usePicture } from './Photos'

/** How a photo is moved and enlarged for comparing, in parts of the frame. The photo itself stays as it is. */
interface Framing { scale: number; x: number; y: number }
const WHOLE: Framing = { scale: 1, x: 0, y: 0 }
const clamp = (n: number, low: number, high: number) => Math.min(Math.max(n, low), high)

/** Two photos on top of each other with a divider to slide: the older one on the left. Each can be moved to match the other. */
export function Compare({ photos }: { photos: [Photo, Photo] }) {
  const [split, setSplit] = useState(50)
  const [framings, setFramings] = useState<[Framing, Framing]>([WHOLE, WHOLE])
  /** Which photo is being matched to the other: 0 the older one, 1 the newer one. */
  const [fitting, setFitting] = useState<0 | 1 | null>(null)
  const fingers = useRef(new Map<number, { x: number; y: number }>())
  const change = (how: (f: Framing) => Framing) =>
    setFramings((all) => all.map((f, i) => (i === fitting ? how(f) : f)) as [Framing, Framing])
  const zoom = (by: number) => change((f) => ({ ...f, scale: clamp(f.scale * by, 0.5, 6) }))

  const slide = (e: PointerEvent, frame: DOMRect) => setSplit(clamp(((e.clientX - frame.left) / frame.width) * 100, 0, 100))
  const down = (e: PointerEvent<HTMLDivElement>) => {
    e.currentTarget.setPointerCapture(e.pointerId)
    fingers.current.set(e.pointerId, { x: e.clientX, y: e.clientY })
    if (fitting === null) slide(e, e.currentTarget.getBoundingClientRect())
  }
  const move = (e: PointerEvent<HTMLDivElement>) => {
    const last = fingers.current.get(e.pointerId)
    if (!last) return
    const frame = e.currentTarget.getBoundingClientRect()
    if (fitting === null) return slide(e, frame)
    const other = [...fingers.current].find(([id]) => id !== e.pointerId)?.[1]
    fingers.current.set(e.pointerId, { x: e.clientX, y: e.clientY })
    // Two fingers each move it by half.
    const part = other ? 2 : 1
    change((f) => ({ ...f, x: clamp(f.x + (e.clientX - last.x) / frame.width / part, -2, 2), y: clamp(f.y + (e.clientY - last.y) / frame.height / part, -2, 2) }))
    if (other) zoom(Math.hypot(e.clientX - other.x, e.clientY - other.y) / Math.max(Math.hypot(last.x - other.x, last.y - other.y), 1))
  }
  const up = (e: PointerEvent) => fingers.current.delete(e.pointerId)

  const [older, newer] = photos
  // The one being moved is seen through, on top.
  const order = fitting === 0 ? [1, 0] as const : [0, 1] as const
  return (
    <div className="compare">
      <div className="frame" style={{ aspectRatio: `${older.width} / ${older.height}`, width: `min(100%, ${(65 * older.width) / older.height}vh)` }} onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up}>
        {order.map((i) => (
          <div key={i} style={fitting === null ? (i === 1 ? { clipPath: `inset(0 0 0 ${split}%)` } : undefined) : { opacity: i === fitting ? 0.5 : 1 }}>
            <Framed photo={photos[i]} by={framings[i]} />
          </div>
        ))}
        {fitting === null && <span className="divider" style={{ left: `${split}%` }} />}
        {fitting !== 1 && <span className="label">{fullDay(older.taken_on)}</span>}
        {fitting !== 0 && <span className="label newer">{fullDay(newer.taken_on)}</span>}
      </div>
      {fitting === null ? (
        <div className="buttons">
          <input type="range" aria-label="Granica między zdjęciami" value={split} onChange={(e) => setSplit(Number(e.target.value))} />
          <button type="button" onClick={() => setFitting(0)}>Dopasuj kadr</button>
        </div>
      ) : (
        <>
          <p className="hint">Przesuwaj zdjęcie i powiększaj, aż pokryje się z drugim. Oryginał się nie zmieni.</p>
          <div className="buttons">
            <button type="button" aria-pressed={fitting === 0} onClick={() => setFitting(0)}>Wcześniejsze</button>
            <button type="button" aria-pressed={fitting === 1} onClick={() => setFitting(1)}>Późniejsze</button>
            <button type="button" aria-label="Pomniejsz" onClick={() => zoom(1 / 1.05)}>−</button>
            <button type="button" aria-label="Powiększ" onClick={() => zoom(1.05)}>+</button>
            <button type="button" onClick={() => setFramings([WHOLE, WHOLE])}>Od nowa</button>
            <button type="button" className="primary" onClick={() => setFitting(null)}>Gotowe</button>
          </div>
        </>
      )}
    </div>
  )
}

function Framed({ photo, by }: { photo: Photo; by: Framing }) {
  const url = usePicture(photo.id, 'full')
  return url && <img src={url} alt="" draggable={false} style={{ transform: `translate(${by.x * 100}%, ${by.y * 100}%) scale(${by.scale})` }} />
}
