import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OComparisonOption from '~/components/domain/OComparisonOption.vue'
import OInfeasibleResult from '~/components/domain/OInfeasibleResult.vue'
import type { MoneyValue } from '~/utils/format'
import { compareTotals, type ComparisonOption, type PurchaseLine, type SupplierPart } from '~/utils/purchase-view'

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })
const flat = (html: string) =>
  html.replace(/<[^>]+>/g, ' ').replace(/&nbsp;|[\u00A0\u202F]/g, ' ').replace(/\s+/g, ' ').trim()
const bareZero = /(^|\s)0 ₸/

// Synthetic QA example T-06.
const milk = (packs: number, packSize: number, price: number): PurchaseLine => ({
  id: `milk-${packSize}`,
  product: 'Молоко 3,2%',
  packLabel: `${packSize} × 1 л`,
  packSize,
  unit: 'l',
  packs,
  packPrice: kzt(price),
  needed: 20,
})
const partA: SupplierPart = { supplierId: 'a', supplierName: 'Поставщик A', lines: [milk(2, 12, 7200)], delivery: { status: 'known', amount: kzt(2500) } }
const partB: SupplierPart = { supplierId: 'b', supplierName: 'Поставщик B', lines: [milk(4, 6, 3900)], delivery: { status: 'free_confirmed' } }
const optionA: ComparisonOption = { id: 'a', name: 'A', strategy: 'selected_suppliers_only', completeness: 'complete', parts: [partA] }
const optionB: ComparisonOption = { id: 'b', name: 'B', strategy: 'lowest_confirmed_cost', completeness: 'complete', parts: [partB] }
const optionBUnknown: ComparisonOption = { ...optionB, completeness: 'partial', parts: [{ ...partB, delivery: { status: 'needs_clarification' } }] }

const textOf = async (option: ComparisonOption, props: Record<string, unknown> = {}) => {
  const wrapper = await mountSuspended(OComparisonOption, { props: { option, ...props } })
  return { wrapper, text: flat(wrapper.html()) }
}

describe('OComparisonOption', () => {
  it('T-06 variant A: goods, delivery and full total are separate; overbuy 4 л is visible', async () => {
    const { text } = await textOf(optionA)
    expect(text).toContain('Вариант A')
    expect(text).toContain('Только выбранные поставщики')
    expect(text).toContain('1 поставщик')
    expect(text).toContain('Все позиции покрыты')
    expect(text).toContain('Товары 14 400 ₸')
    expect(text).toContain('Доставка 2 500 ₸')
    expect(text).toContain('Полный итог 16 900 ₸')
    expect(text).toContain('Перепокупка 4 л · +2 400 ₸')
  })

  it('T-06 variant B: delivery is free only because it is confirmed; the total is 15 600 ₸', async () => {
    const { text } = await textOf(optionB)
    expect(text).toContain('Ниже подтверждённая стоимость')
    expect(text).toContain('Бесплатно — подтверждено')
    expect(text).toContain('Полный итог 15 600 ₸')
    expect(text).toContain('Перепокупка 4 л')
    expect(text).not.toMatch(bareZero)
  })

  it('unknown delivery: preliminary, 15 600 ₸ is a known amount and the total is not confirmed', async () => {
    const { text } = await textOf(optionBUnknown)
    expect(text).toContain('Предварительный вариант')
    expect(text).toContain('Доставка не уточнена')
    expect(text).toContain('Итог не подтверждён')
    expect(text).toContain('Известная сумма: 15 600 ₸')
    expect(text).not.toContain('Полный итог')
    expect(text).not.toContain('Все позиции покрыты')
    expect(text).not.toMatch(bareZero)
    expect(text).not.toContain('Бесплатно')
  })

  it('treats a variant marked «complete» with an unknown delivery as preliminary', async () => {
    const { text } = await textOf({ ...optionBUnknown, completeness: 'complete' })
    expect(text).toContain('Предварительный вариант')
    expect(text).not.toContain('Все позиции покрыты')
  })

  it('shows overbuy only when there is one', async () => {
    const exact: ComparisonOption = { ...optionA, parts: [{ ...partA, lines: [{ ...partA.lines[0]!, needed: 24 }] }] }
    expect((await textOf(exact)).text).not.toContain('Перепокупка')
  })

  it('shows a difference only against an explicit baseline and never calls it a saving', async () => {
    const withoutBaseline = await textOf(optionB)
    expect(withoutBaseline.text).not.toContain('дешевле')
    expect(withoutBaseline.text).not.toContain('дороже')

    const { text } = await textOf(optionB, { difference: compareTotals(optionB, optionA) })
    expect(text).toContain('на 1 300 ₸ дешевле варианта A')
    expect(text.toLowerCase()).not.toContain('экономи')

    const higher = await textOf(optionA, { difference: compareTotals(optionA, optionB) })
    expect(higher.text).toContain('на 1 300 ₸ дороже варианта B')
  })

  it('selection: emits select with the id, and a selected variant is pressed and does not re-emit', async () => {
    const { wrapper } = await textOf(optionA)
    const button = wrapper.get('button[aria-pressed]')
    expect(button.attributes('aria-pressed')).toBe('false')
    await button.trigger('click')
    expect(wrapper.emitted('select')).toEqual([['a']])

    const selected = await mountSuspended(OComparisonOption, { props: { option: optionA, selected: true } })
    const pressed = selected.get('button[aria-pressed]')
    expect(pressed.attributes('aria-pressed')).toBe('true')
    expect(pressed.text()).toContain('Вариант выбран')
    await pressed.trigger('click')
    expect(selected.emitted('select')).toBeUndefined()
  })

  it('can hide the select button', async () => {
    const { wrapper } = await textOf(optionA, { selectable: false })
    expect(wrapper.find('button[aria-pressed]').exists()).toBe(false)
  })

  it('pluralizes the supplier count', async () => {
    const two: ComparisonOption = { ...optionA, parts: [partA, partB] }
    expect((await textOf(two)).text).toContain('2 поставщика')
  })

  it('names the breakdown disclosure per supplier', async () => {
    const { text } = await textOf(optionA)
    expect(text).toContain('Состав по поставщикам')
  })
})

describe('OInfeasibleResult', () => {
  const reasons = [
    { id: 'packs', text: 'Перепокупка запрещена, а фасовки только 12 × 1 л и 6 × 1 л', constraint: { key: 'overbuy', label: 'перепокупка' } },
    { id: 'limit', text: 'Лимит поставщиков не позволяет объединить предложения' },
  ]

  it('states «Нет допустимого варианта» with every blocking reason', async () => {
    const wrapper = await mountSuspended(OInfeasibleResult, { props: { reasons, appliedConstraints: ['Перепокупка запрещена'] } })
    const text = wrapper.text()
    expect(text).toContain('Нет допустимого варианта')
    expect(text).toContain('Перепокупка запрещена, а фасовки только 12 × 1 л и 6 × 1 л')
    expect(text).toContain('Лимит поставщиков не позволяет объединить предложения')
    expect(text).toContain('Ограничения не изменены')
    expect(text).toContain('ничего не ослабляет сам')
  })

  it('lets the user revise constraints: only emits, never changes anything itself', async () => {
    const wrapper = await mountSuspended(OInfeasibleResult, { props: { reasons } })
    expect(wrapper.emitted('edit-constraints')).toBeUndefined()

    const buttons = wrapper.findAll('button')
    expect(buttons).toHaveLength(2) // one per constraint reason + the general action
    await buttons.find(button => button.text().includes('Пересмотреть: перепокупка'))!.trigger('click')
    await buttons.find(button => button.text().includes('Изменить ограничения'))!.trigger('click')
    expect(wrapper.emitted('edit-constraints')).toEqual([['overbuy'], []])
  })
})
