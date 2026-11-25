import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { surfaceColors, themeColorMeta } from '~/utils/theme-color'

const tokens = readFileSync(join(__dirname, '../../app/assets/css/tokens.css'), 'utf8')

describe('theme-color from tokens (D-41)', () => {
  it('reads --surface of both themes from the real tokens.css', () => {
    const colors = surfaceColors(tokens)
    expect(colors).not.toBeNull()
    expect(colors!.light).toMatch(/^#[0-9a-f]{3,8}$/i)
    expect(colors!.dark).toMatch(/^#[0-9a-f]{3,8}$/i)
    expect(colors!.light).not.toBe(colors!.dark)
  })

  it('returns null when the dark block is missing', () => {
    expect(surfaceColors(':root { --surface: #fff; }')).toBeNull()
  })

  it('system → two media-matched tags', () => {
    const meta = themeColorMeta({ light: 'L', dark: 'D' }, 'system')
    expect(meta.map(m => [m.media, m.content])).toEqual([
      ['(prefers-color-scheme: light)', 'L'],
      ['(prefers-color-scheme: dark)', 'D'],
    ])
  })

  it('an explicit choice → one tag with that colour', () => {
    expect(themeColorMeta({ light: 'L', dark: 'D' }, 'dark')).toEqual([{ key: 'theme-color', name: 'theme-color', content: 'D' }])
    expect(themeColorMeta({ light: 'L', dark: 'D' }, 'light')[0]?.content).toBe('L')
  })
})
