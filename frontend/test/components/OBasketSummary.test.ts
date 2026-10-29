import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OBasketSummary from '~/components/domain/OBasketSummary.vue'
import type { MoneyValue } from '~/utils/format'
import type { PurchaseLine, SupplierPart } from '~/utils/purchase-view'

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })
const flat = (html: string) =>
  html.replace(/<[^>]+>/g, ' ').replace(/&nbsp;|[\u00A0\u202F]/g, ' ').replace(/\s+/g, ' ').trim()
// A bare «0 ₸» amount (not the tail of «10 000 ₸»).
const bareZero = /(^|\s)0 ₸/

const milk: PurchaseLine = { id: 'milk', product: 'Молоко 3,2%', packLabel: '6 × 1 л', packSize: 6, unit: 'l', packs: 4, packPrice: kzt(3900), needed: 20 }
const partWith = (delivery: SupplierPart['delivery'], extra: Partial<SupplierPart> = {}): SupplierPart => ({
  supplierId: 'b',
  supplierName: 'Поставщик B',
  lines: [milk],
  delivery,
  ...extra,
})

const textOf = async (parts: SupplierPart[], props: { purchaseStatus?: 'draft' | 'calculated' | 'recalculation_required', unclosedCount?: number } = {}) => {
  const wrapper = await mountSuspended(OBasketSummary, {
    props: { parts, purchaseStatus: props.purchaseStatus ?? 'calculated', unclosedCount: props.unclosedCount },
    slots: { action: () => 'Подготовить запросы' },
  })
  return { wrapper, text: flat(wrapper.html()) }
}

describe('OBasketSummary', () => {
  it('unknown delivery: not confirmed, the known sum is separate and there is no «0 ₸» delivery', async () => {
    const { text } = await textOf([partWith({ status: 'needs_clarification' })])
    expect(text).toContain('Доставка не уточнена')
    expect(text).toContain('Итог не подтверждён')
    expect(text).toContain('Известная сумма: 15 600 ₸')
    expect(text).not.toContain('Полный итог')
    expect(text).not.toMatch(bareZero)
    expect(text).not.toContain('Бесплатно')
  })

  it('shows free delivery only when it is explicitly confirmed, and then the total is confirmed', async () => {
    const { text } = await textOf([partWith({ status: 'free_confirmed' })])
    expect(text).toContain('Бесплатно — подтверждено')
    expect(text).toContain('Полный итог')
    expect(text).toContain('15 600 ₸')
    expect(text).not.toContain('Итог не подтверждён')
    expect(text).not.toMatch(bareZero)
  })

  it('a known delivery amount is added to the confirmed total', async () => {
    const { text } = await textOf([partWith({ status: 'known', amount: kzt(2500) })])
    expect(text).toContain('2 500 ₸')
    expect(text).toContain('Полный итог')
    expect(text).toContain('18 100 ₸')
  })

  it('shows delivery per supplier and flags only the one that is unknown', async () => {
    const second: SupplierPart = { ...partWith({ status: 'known', amount: kzt(1500) }), supplierId: 'a', supplierName: 'Поставщик A' }
    const { text } = await textOf([partWith({ status: 'needs_clarification' }), second])
    expect(text).toContain('Доставка · Поставщик B')
    expect(text).toContain('Доставка · Поставщик A')
    expect(text.match(/Доставка не уточнена/g)).toHaveLength(1)
    expect(text).toContain('Итог не подтверждён')
  })

  it('a missing pack price is not summed as 0: goods are only the known part', async () => {
    const syrup: PurchaseLine = { ...milk, id: 'syrup', product: 'Сироп', packPrice: null }
    const { text } = await textOf([partWith({ status: 'free_confirmed' }, { lines: [milk, syrup] })])
    expect(text).toContain('Товары (известная часть)')
    expect(text).toContain('Позиций без цены: 1')
    expect(text).toContain('Итог не подтверждён')
    expect(text).not.toContain('Полный итог')
  })

  it('counts positions without an offer and keeps them out of a confirmed-looking total', async () => {
    const { text } = await textOf([partWith({ status: 'free_confirmed' })], { unclosedCount: 2 })
    expect(text).toContain('2 позиции без предложения — не входят в итог')
    expect(text).toContain('Итог не подтверждён')
    expect(text).not.toContain('Полный итог')
  })

  it('uses the right plural for the unclosed positions', async () => {
    expect((await textOf([partWith({ status: 'free_confirmed' })], { unclosedCount: 1 })).text).toContain('1 позиция без предложения — не входит в итог')
    expect((await textOf([partWith({ status: 'free_confirmed' })], { unclosedCount: 5 })).text).toContain('5 позиций без предложения — не входят в итог')
  })

  it('shows the purchase status through the shared vocabulary', async () => {
    expect((await textOf([partWith({ status: 'free_confirmed' })], { purchaseStatus: 'draft' })).text).toContain('Черновик')
    expect((await textOf([partWith({ status: 'free_confirmed' })])).text).toContain('Рассчитано')
  })

  it('after changes: «Нужен пересчёт», old sums, and the total is not shown as confirmed', async () => {
    const { text } = await textOf([partWith({ status: 'free_confirmed' })], { purchaseStatus: 'recalculation_required' })
    expect(text).toContain('Нужен пересчёт')
    expect(text).toContain('пересчитайте закупку')
    expect(text).toContain('Итог не подтверждён')
    expect(text).toContain('По прошлому расчёту: 15 600 ₸')
    expect(text).not.toContain('Полный итог')
  })

  it('shows overbuy only when there is one', async () => {
    const withOverbuy = await textOf([partWith({ status: 'free_confirmed' })])
    expect(withOverbuy.text).toContain('Перепокупка 4 л · +2 600 ₸')
    const exact = await textOf([partWith({ status: 'free_confirmed' }, { lines: [{ ...milk, needed: 24 }] })])
    expect(exact.text).not.toContain('Перепокупка')
  })

  it('renders the primary action slot and states that this is not an accepted order', async () => {
    const { text } = await textOf([partWith({ status: 'free_confirmed' })])
    expect(text).toContain('Подготовить запросы')
    expect(text).toContain('не заказ, принятый поставщиком')
  })
})
