export interface Packed { name: string; content: Blob }

const CRC = Uint32Array.from({ length: 256 }, (_, n) => {
  for (let i = 0; i < 8; i++) n = n & 1 ? (n >>> 1) ^ 0xedb88320 : n >>> 1
  return n
})

export function crc32(bytes: Uint8Array): number {
  let crc = ~0
  for (const byte of bytes) crc = (crc >>> 8) ^ CRC[(crc ^ byte) & 0xff]!
  return ~crc >>> 0
}

/** Little-endian numbers, each with its size in bytes. */
function numbers(...values: [value: number, size: 2 | 4][]): Uint8Array<ArrayBuffer> {
  const bytes = new DataView(new ArrayBuffer(values.reduce((all, [, size]) => all + size, 0)))
  let at = 0
  for (const [value, size] of values) {
    if (size === 2) bytes.setUint16(at, value, true)
    else bytes.setUint32(at, value, true)
    at += size
  }
  return new Uint8Array(bytes.buffer)
}

/**
 * A ZIP archive of files as they are: photos wouldn't get any smaller. Only one of them is read into memory at a time.
 * Below 4 GB and 65,535 files.
 */
export async function zip(files: Packed[], at: Date): Promise<Blob> {
  const time = (at.getHours() << 11) | (at.getMinutes() << 5) | (at.getSeconds() >> 1)
  const day = ((at.getFullYear() - 1980) << 9) | ((at.getMonth() + 1) << 5) | at.getDate()
  const parts: BlobPart[] = []
  const directory: BlobPart[] = []
  let [offset, listed] = [0, 0]
  for (const { name, content } of files) {
    const title = new TextEncoder().encode(name)
    const crc = crc32(new Uint8Array(await content.arrayBuffer()))
    // Version 2.0, names in UTF-8, not compressed.
    const about = numbers([20, 2], [0x800, 2], [0, 2], [time, 2], [day, 2], [crc, 4], [content.size, 4], [content.size, 4], [title.length, 2], [0, 2])
    parts.push(numbers([0x04034b50, 4]), about, title, content)
    directory.push(numbers([0x02014b50, 4], [20, 2]), about, numbers([0, 2], [0, 2], [0, 2], [0, 4], [offset, 4]), title)
    offset += 4 + about.length + title.length + content.size
    listed += 6 + about.length + 14 + title.length
  }
  const end = numbers([0x06054b50, 4], [0, 2], [0, 2], [files.length, 2], [files.length, 2], [listed, 4], [offset, 4], [0, 2])
  return new Blob([...parts, ...directory, end], { type: 'application/zip' })
}
