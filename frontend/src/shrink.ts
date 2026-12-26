/** The longer side of a photo as the API keeps it, in pixels. */
const SIDE = 1920

/** The size of a picture that fits in `side`, or null when it fits already. */
export function fitted(width: number, height: number, side = SIDE): { width: number; height: number } | null {
  const scale = side / Math.max(width, height)
  if (scale >= 1) return null
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) }
}

let last: Promise<unknown> = Promise.resolve()

/**
 * Scales a photo down before it is sent, as the API would do anyway. The file itself comes back when it is small enough,
 * or when the browser can't read it: the API then says what is wrong. One at a time, since an open photo takes a lot of memory.
 */
export function shrink(file: File): Promise<Blob> {
  const next = last.then(() => scaled(file)).catch(() => file)
  last = next
  return next
}

async function scaled(file: File): Promise<Blob> {
  // Upright, whatever the metadata says about turning it.
  const picture = await createImageBitmap(file, { imageOrientation: 'from-image' })
  try {
    const size = fitted(picture.width, picture.height)
    if (!size) return file
    const canvas = Object.assign(document.createElement('canvas'), size)
    const context = canvas.getContext('2d')!
    context.imageSmoothingQuality = 'high'
    context.drawImage(picture, 0, 0, size.width, size.height)
    const small = await new Promise<Blob | null>((done) => canvas.toBlob(done, 'image/jpeg', 0.9))
    return small && small.size < file.size ? small : file
  } finally {
    picture.close()
  }
}
