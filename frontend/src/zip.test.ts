import { expect, test } from 'vitest'
import { crc32, zip } from './zip'

const bytes = (text: string) => new TextEncoder().encode(text)

test('checksums', () => {
  expect(crc32(bytes('123456789'))).toBe(0xcbf43926)
})

test('an archive says where each file is', async () => {
  const files = [{ name: 'żółta/róża.csv', content: 'Róża;żółta' }, { name: 'pusty.txt', content: '' }]
  const archive = await zip(files.map((f) => ({ name: f.name, content: new Blob([f.content]) })), new Date(2026, 4, 10, 12, 30))
  const all = new Uint8Array(await archive.arrayBuffer())
  const view = new DataView(all.buffer)
  const text = (at: number, length: number) => new TextDecoder().decode(all.slice(at, at + length))
  const end = all.length - 22
  expect([view.getUint32(end, true), view.getUint16(end + 10, true)]).toEqual([0x06054b50, 2])
  let at = view.getUint32(end + 16, true)
  expect(at + view.getUint32(end + 12, true)).toBe(end)
  for (const { name, content } of files) {
    const [size, title, start] = [view.getUint32(at + 20, true), view.getUint16(at + 28, true), view.getUint32(at + 42, true)]
    expect(view.getUint32(at, true)).toBe(0x02014b50)
    expect(view.getUint32(at + 16, true)).toBe(crc32(bytes(content)))
    expect(text(at + 46, title)).toBe(name)
    expect(view.getUint32(start, true)).toBe(0x04034b50)
    expect(text(start + 30 + title, size)).toBe(content)
    at += 46 + title
  }
})
