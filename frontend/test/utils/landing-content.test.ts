import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const html = readFileSync(resolve(process.cwd(), 'server/assets/landing/index.html'), 'utf8')

describe('landing content (D-43)', () => {
  it('has no demo figures and no invented quotes', () => {
    expect(html).not.toMatch(/демо-данные/i)
    expect(html).not.toContain('pill-demo')
    expect(html).not.toContain('class="quote')
    expect(html).not.toContain('data-stat')
  })

  it('keeps the marks of a goal and of a forecast', () => {
    const section = (id: string) => html.slice(html.indexOf(`id="${id}"`), html.indexOf('</section>', html.indexOf(`id="${id}"`)))
    expect(section('research')).toContain('Цель пилота')
    expect(section('research')).toMatch(/Поиск нового поставщика<\/h3><span class="r-meta">Оценка/)
    expect(section('investors')).toContain('Прогноз')
    expect(html.slice(html.indexOf('class="proof-grid"'), html.indexOf('id="why"'))).toContain('Цель пилота')
  })

  it('uses only icons that exist on the page', () => {
    const used = [...html.matchAll(/href="#(i-[a-z-]+)"/g)].map(match => match[1])
    for (const icon of new Set(used)) expect(html).toContain(`<symbol id="${icon}"`)
  })
})
