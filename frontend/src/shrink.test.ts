import { expect, test } from 'vitest'
import { fitted } from './shrink'

test('a photo is scaled down to the screen of a phone, never up', () => {
  expect(fitted(4000, 3000)).toEqual({ width: 1920, height: 1440 })
  expect(fitted(3000, 4000)).toEqual({ width: 1440, height: 1920 })
  expect(fitted(1920, 1080)).toBeNull()
  expect(fitted(9000, 2)).toEqual({ width: 1920, height: 1 })
})
