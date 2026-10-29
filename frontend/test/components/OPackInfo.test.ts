import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OPackInfo from '~/components/domain/OPackInfo.vue'

const pack = { count: 12, size: 1, unit: 'l' as const }
// <dt>/<dd> pairs are separate flex items, so the DOM text has no spaces between them: compare without whitespace.
const compact = (value: string) => value.replace(/\s+/g, '')
const text = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) => compact(wrapper.text())

describe('OPackInfo', () => {
  it('T-06: shows 2 packs, 24 л bought and the 4 л surplus', async () => {
    const wrapper = await mountSuspended(OPackInfo, { props: { need: { value: 20, unit: 'l' }, pack } })
    const content = text(wrapper)
    expect(content).toContain(compact('12 × 1 л'))
    expect(content).toContain(compact('Упаковок 2'))
    expect(content).toContain(compact('Покупаем 24 л'))
    expect(content).toContain(compact('Лишний объём 4 л'))
  })

  it('asks for consent when overbuy is not allowed (the default)', async () => {
    const wrapper = await mountSuspended(OPackInfo, { props: { need: { value: 20, unit: 'l' }, pack } })
    expect(text(wrapper)).toContain(compact('Перепокупка 4 л не разрешена — нужно согласие'))
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
  })

  it('states the overbuy as information once the cafe allows it', async () => {
    const wrapper = await mountSuspended(OPackInfo, {
      props: { need: { value: 20, unit: 'l' }, pack, overbuyAllowed: true },
    })
    const content = text(wrapper)
    expect(content).toContain(compact('Перепокупка 4 л'))
    expect(content).not.toContain(compact('не разрешена'))
    expect(content).not.toContain(compact('нужно согласие'))
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
  })

  it('shows no overbuy notice when the need is whole packs', async () => {
    const wrapper = await mountSuspended(OPackInfo, { props: { need: { value: 24, unit: 'l' }, pack } })
    const content = text(wrapper)
    expect(content).toContain(compact('Лишний объём нет'))
    expect(content).not.toContain(compact('Перепокупка'))
  })

  it('does not convert different units and asks for confirmation', async () => {
    const wrapper = await mountSuspended(OPackInfo, { props: { need: { value: 5, unit: 'kg' }, pack } })
    const content = text(wrapper)
    expect(content).toContain(compact('Единицы не сопоставимы — нужно подтверждение'))
    expect(content).not.toContain(compact('Упаковок'))
    expect(content).not.toContain(compact('Покупаем'))
  })

  it('waits for a quantity instead of computing 0 packs', async () => {
    const wrapper = await mountSuspended(OPackInfo, { props: { need: { value: null, unit: 'l' }, pack } })
    const content = text(wrapper)
    expect(content).toContain(compact('Укажите нужное количество'))
    expect(content).not.toContain(compact('Упаковок'))
  })

  it('shows the pack price and an unknown overbuy cost as an explicit state, not 0', async () => {
    const known = await mountSuspended(OPackInfo, {
      props: {
        need: { value: 20, unit: 'l' },
        pack,
        packPrice: { amount: '7200', currency: 'KZT' },
        overbuyCost: { amount: '2400', currency: 'KZT' },
      },
    })
    expect(text(known)).toContain(compact('Цена упаковки 7 200 ₸ за упаковку'))
    expect(text(known)).toContain(compact('Стоимость лишнего объёма 2 400 ₸'))

    const unknown = await mountSuspended(OPackInfo, {
      props: { need: { value: 20, unit: 'l' }, pack, packPrice: null, overbuyCost: null },
    })
    expect(text(unknown)).toContain(compact('Цена неизвестна'))
    expect(text(unknown)).not.toContain(compact('0 ₸'))
  })
})
