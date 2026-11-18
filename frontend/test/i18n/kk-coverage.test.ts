import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

// D-28: the Kazakh text is an AI draft; this test guards the structure only (keys and placeholders).
const root = join(__dirname, '../../i18n/locales')

type Flat = Record<string, string>

const flatten = (node: unknown, prefix = '', out: Flat = {}): Flat => {
  for (const [key, value] of Object.entries(node as Record<string, unknown>)) {
    const path = prefix ? `${prefix}.${key}` : key
    if (value && typeof value === 'object') flatten(value, path, out)
    else out[path] = String(value)
  }
  return out
}

const placeholders = (text: string) => (text.match(/\{[^}]*\}|@:[\w.]+/g) ?? []).sort()

const load = (locale: string, file: string) =>
  flatten(JSON.parse(readFileSync(join(root, locale, file), 'utf8')))

describe('kk locale covers ru', () => {
  const files = readdirSync(join(root, 'ru')).filter(f => f.endsWith('.json'))

  it('has the same set of files', () => {
    expect(readdirSync(join(root, 'kk')).filter(f => f.endsWith('.json')).sort()).toEqual([...files].sort())
  })

  for (const file of files) {
    it(`${file}: same keys and placeholders`, () => {
      const ru = load('ru', file)
      const kk = load('kk', file)
      expect(Object.keys(kk).sort()).toEqual(Object.keys(ru).sort())
      for (const key of Object.keys(ru)) {
        expect(placeholders(kk[key] ?? ''), `${file}:${key}`).toEqual(placeholders(ru[key] ?? ''))
        expect((kk[key] ?? '').trim(), `${file}:${key} is empty`).not.toBe('')
      }
    })
  }
})
