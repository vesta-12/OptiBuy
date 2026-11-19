// @vitest-environment happy-dom
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { findVisibleTarget, resolveTourSteps, TOURS, type TourStepDef } from '~/utils/tours'

const root = join(__dirname, '../../i18n/locales')

const lookup = (locale: string, key: string): unknown => {
  const tree = JSON.parse(readFileSync(join(root, locale, 'tour.json'), 'utf8')) as Record<string, unknown>
  return key.split('.').reduce<unknown>((node, part) => (node && typeof node === 'object' ? (node as Record<string, unknown>)[part] : undefined), tree)
}

describe('tour definitions', () => {
  const steps = Object.entries(TOURS).flatMap(([tour, defs]) => defs.map(def => ({ tour, def })))

  it('keeps every tour short (1–4 steps)', () => {
    for (const [tour, defs] of Object.entries(TOURS)) {
      expect(defs.length, tour).toBeGreaterThanOrEqual(1)
      expect(defs.length, tour).toBeLessThanOrEqual(4)
    }
  })

  for (const locale of ['ru', 'kk']) {
    it(`has a title and a body for every step in ${locale}`, () => {
      for (const { tour, def } of steps) {
        for (const key of [def.titleKey, def.bodyKey]) {
          const text = lookup(locale, key)
          expect(typeof text === 'string' && text.trim() !== '', `${locale}:${tour}:${key}`).toBe(true)
        }
      }
    })
  }

  it('has the button, progress and menu labels in both locales', () => {
    for (const locale of ['ru', 'kk']) {
      for (const key of ['tour.buttons.next', 'tour.buttons.prev', 'tour.buttons.done', 'tour.buttons.skipAll', 'tour.buttons.close', 'tour.progress', 'tour.menu.restart']) {
        expect(typeof lookup(locale, key), `${locale}:${key}`).toBe('string')
      }
    }
  })
})

type Box = { width: number, height: number }

const mount = (html: string, boxes: Record<string, Box>): void => {
  document.body.innerHTML = html
  document.querySelectorAll<HTMLElement>('[data-box]').forEach((element) => {
    const box = boxes[element.dataset.box ?? ''] ?? { width: 0, height: 0 }
    element.getBoundingClientRect = () => ({ ...box, x: 0, y: 0, top: 0, left: 0, right: box.width, bottom: box.height, toJSON: () => ({}) })
  })
}

describe('visible target resolution', () => {
  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('picks the first visible element when a target exists twice', () => {
    mount(
      '<nav data-tour="nav" data-box="hidden"></nav><nav data-tour="nav" data-box="shown" id="visible"></nav>',
      { hidden: { width: 0, height: 0 }, shown: { width: 200, height: 40 } },
    )
    expect(findVisibleTarget('nav')?.id).toBe('visible')
  })

  it('skips elements hidden with display:none or visibility:hidden', () => {
    mount(
      '<div data-tour="a" data-box="a" style="display:none"></div><div data-tour="a" data-box="a" style="visibility:hidden"></div><div data-tour="a" data-box="a" id="ok"></div>',
      { a: { width: 10, height: 10 } },
    )
    expect(findVisibleTarget('a')?.id).toBe('ok')
  })

  it('returns null when nothing is visible or the anchor is missing', () => {
    mount('<div data-tour="a" data-box="a"></div>', { a: { width: 0, height: 0 } })
    expect(findVisibleTarget('a')).toBeNull()
    expect(findVisibleTarget('missing')).toBeNull()
  })

  it('drops steps whose target is not visible and keeps the welcome step', () => {
    mount(
      '<div data-tour="shown" data-box="shown"></div><div data-tour="hidden" data-box="hidden"></div>',
      { shown: { width: 5, height: 5 }, hidden: { width: 0, height: 0 } },
    )
    const defs: TourStepDef[] = [
      { titleKey: 'w.title', bodyKey: 'w.body' },
      { target: 'shown', titleKey: 's.title', bodyKey: 's.body' },
      { target: 'hidden', titleKey: 'h.title', bodyKey: 'h.body' },
      { target: 'absent', titleKey: 'a.title', bodyKey: 'a.body' },
    ]
    const resolved = resolveTourSteps(defs)
    expect(resolved.map(step => step.def.titleKey)).toEqual(['w.title', 's.title'])
    expect(resolved[0]?.element).toBeNull()
    expect(resolved[1]?.element).toBe(document.querySelector('[data-tour="shown"]'))
  })

  it('returns no steps when no target is visible', () => {
    mount('', {})
    expect(resolveTourSteps([{ target: 'x', titleKey: 't', bodyKey: 'b' }])).toEqual([])
  })
})
