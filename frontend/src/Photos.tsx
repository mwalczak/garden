import { useEffect, useMemo, useState } from 'react'
import type { Photo } from './api'
import { fullDay } from './dates'
import { useGarden } from './garden'
import { count } from './labels'
import { ConfirmButton, Dialog, useToast } from './ui'

/** The API needs the session for a picture, so an `<img>` can't load it by itself. */
export function usePicture(id: string, size: 'small' | 'full'): string | null {
  const { calls } = useGarden()
  const [url, setUrl] = useState<string | null>(null)
  useEffect(() => {
    let made: string | null = null
    let current = true
    calls.picture(id, size).then(
      (blob) => {
        if (current) setUrl((made = URL.createObjectURL(blob)))
      },
      () => {},
    )
    return () => {
      current = false
      if (made) URL.revokeObjectURL(made)
    }
  }, [calls, id, size])
  return url
}

export type Shows = Partial<Pick<Photo, 'occurrence_id' | 'check_id' | 'product_id' | 'task_id'>>

/** Sends photos of something just saved; says how many failed. */
export function useSendPhotos() {
  const { calls } = useGarden()
  const toast = useToast()
  return async (files: File[], day: string, shows: Shows) => {
    const sent = await Promise.allSettled(files.map((f) => calls.addPhoto(f, day, shows)))
    const failed = sent.filter((s) => s.status === 'rejected').length
    if (failed > 0) toast(`Zapisano, ale nie wysłano: ${count(failed, 'zdjęcie', 'zdjęcia', 'zdjęć')}. Dodaj je ponownie.`)
  }
}

/** Thumbnails that open the whole picture. */
export function Photos({ photos, busy, onDelete }: { photos: Photo[]; busy: boolean; onDelete: (id: string) => Promise<unknown> }) {
  const [open, setOpen] = useState<Photo | null>(null)
  if (photos.length === 0) return null
  return (
    <>
      <ul className="photos">
        {photos.map((p) => <li key={p.id}><Thumbnail photo={p} onOpen={() => setOpen(p)} /></li>)}
      </ul>
      {open && (
        <Dialog title={`Zdjęcie, ${fullDay(open.taken_on)}`} onClose={() => setOpen(null)}>
          <Picture photo={open} />
          {open.notes && <p>{open.notes}</p>}
          <div className="dialog-foot">
            <ConfirmButton confirm="Na pewno usunąć?" disabled={busy} onConfirm={async () => (await onDelete(open.id)) && setOpen(null)}>
              Usuń zdjęcie
            </ConfirmButton>
          </div>
        </Dialog>
      )}
    </>
  )
}

function Thumbnail({ photo, onOpen }: { photo: Photo; onOpen: () => void }) {
  const url = usePicture(photo.id, 'small')
  return (
    <button type="button" aria-label={`Pokaż zdjęcie, ${fullDay(photo.taken_on)}`} onClick={onOpen}>
      {url && <img src={url} alt="" />}
    </button>
  )
}

function Picture({ photo }: { photo: Photo }) {
  const url = usePicture(photo.id, 'full')
  return (
    <div className="picture" style={{ aspectRatio: `${photo.width} / ${photo.height}` }}>
      {url && <img src={url} alt="" />}
    </div>
  )
}

/** Photos chosen to be sent with a form; when `single`, a new one takes the place of the last. */
export function PhotoPicker({ label, files, single = false, onChange }: {
  label: string
  files: File[]
  single?: boolean
  onChange: (files: File[]) => void
}) {
  const previews = useMemo(() => files.map((f) => URL.createObjectURL(f)), [files])
  useEffect(() => () => previews.forEach((url) => URL.revokeObjectURL(url)), [previews])
  return (
    <fieldset className="choices">
      <legend>{label}</legend>
      <ul className="files">
        {files.map((f, i) => (
          <li key={previews[i]}>
            <img src={previews[i]} alt="" />
            <span className="file-name">{f.name}</span>
            <button type="button" className="icon" aria-label={`Usuń ${f.name}`} onClick={() => onChange(files.filter((_, j) => j !== i))}>✕</button>
          </li>
        ))}
      </ul>
      <label className="button file-button">
        {single && files.length > 0 ? 'Zmień zdjęcie' : 'Dodaj zdjęcie'}
        <input
          type="file"
          accept="image/jpeg,image/png,image/webp"
          multiple={!single}
          onChange={(e) => {
            const chosen = [...(e.target.files ?? [])]
            onChange(single ? (chosen.length > 0 ? chosen : files) : [...files, ...chosen])
            e.target.value = ''
          }}
        />
      </label>
    </fieldset>
  )
}
