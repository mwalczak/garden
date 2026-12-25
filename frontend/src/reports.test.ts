import { describe, expect, it } from 'vitest'
import { addFiles, choosePlatform, statusLabel } from './reports'

describe('reports', () => {
  it('names statuses, and shows unknown ones as they are', () => {
    expect(statusLabel('wont_fix')).toBe('Nie będzie zmieniane')
    expect(statusLabel('on_hold')).toBe('on_hold')
    expect(statusLabel('accepted')).toBe('Przyjęte')
  })

  it('starts with the platform from the address, if it is offered', () => {
    const platform = (id: string) => ({ id, label: id })
    const [web, android, ios] = [platform('web'), platform('android'), platform('ios')]
    expect(choosePlatform([android, web], 'android')).toBe('android')
    expect(choosePlatform([android, web], 'ios')).toBe('web')
    expect(choosePlatform([android, web], null)).toBe('web')
    expect(choosePlatform([ios], null)).toBe('ios')
    expect(choosePlatform([], 'android')).toBeNull()
  })

  it('takes up to three images and videos of up to 50 MB', () => {
    const file = (name: string, type = 'image/png', size = 1000) => ({ name, type, size })
    const first = addFiles([file('a.png')], [file('b.pdf', 'application/pdf'), file('c.mp4', 'video/mp4', 50 * 1024 * 1024)])
    expect(first.files.map((f) => f.name)).toEqual(['a.png', 'c.mp4'])
    expect(first.problems).toEqual(['b.pdf: dodaj zdjęcie albo nagranie.'])
    const second = addFiles(first.files, [file('d.mov', 'video/mp4', 50 * 1024 * 1024 + 1), file('e.png'), file('f.png')])
    expect(second.files.map((f) => f.name)).toEqual(['a.png', 'c.mp4', 'e.png'])
    expect(second.problems).toHaveLength(2)
  })
})
