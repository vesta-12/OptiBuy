import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OAssistantPanel from '~/components/domain/OAssistantPanel.vue'
import OHistoryItem from '~/components/domain/OHistoryItem.vue'
import type { HistoryEntry } from '~/utils/purchase-view'

const entry = (patch: Partial<HistoryEntry> = {}): HistoryEntry => ({
  id: 'demo-01',
  title: 'Кофейная станция',
  date: '2026-10-28T12:00:00',
  status: 'calculated',
  requests: [
    { supplierName: 'Поставщик А (демо)', status: 'confirmed_by_user' },
    { supplierName: 'Поставщик Б (демо)', status: 'awaiting_confirmation' },
  ],
  ...patch,
})

describe('OHistoryItem', () => {
  it('shows a partial confirmation per supplier and does not call the whole purchase confirmed', async () => {
    const wrapper = await mountSuspended(OHistoryItem, { props: { entry: entry() } })
    const text = wrapper.text()
    expect(text).toContain('1 из 2 подтвердили')
    expect(text).toContain('Поставщик А (демо)')
    expect(text).toContain('Подтверждено (отметка пользователя)')
    expect(text).toContain('Поставщик Б (демо)')
    expect(text).toContain('Отправлен — ждём ответа')
    expect(text).toContain('Подтверждение одного поставщика не делает всю закупку подтверждённой')
    expect(text).toContain('Рассчитано')
  })

  it('does not show the partial-confirmation note when everyone confirmed', async () => {
    const wrapper = await mountSuspended(OHistoryItem, {
      props: { entry: entry({ requests: [{ supplierName: 'А', status: 'confirmed_by_user' }, { supplierName: 'Б', status: 'confirmed_by_user' }] }) },
    })
    expect(wrapper.text()).toContain('2 из 2 подтвердили')
    expect(wrapper.text()).not.toContain('не делает всю закупку подтверждённой')
  })

  it('says that no requests were prepared for a draft', async () => {
    const wrapper = await mountSuspended(OHistoryItem, { props: { entry: entry({ status: 'draft', requests: [] }) } })
    expect(wrapper.text()).toContain('Черновик')
    expect(wrapper.text()).toContain('Запросы поставщикам ещё не подготовлены')
    expect(wrapper.text()).not.toContain('подтвердили')
  })

  it('repeat emits the entry id and explains that old prices and confirmations are not carried over', async () => {
    const wrapper = await mountSuspended(OHistoryItem, { props: { entry: entry() } })
    expect(wrapper.text()).toContain('Создаст новый черновик; старые цены и подтверждения не переносятся.')
    const button = wrapper.findAll('button').find(item => item.text().includes('Повторить закупку'))!
    expect(button.attributes('aria-describedby')).toBeTruthy()
    await button.trigger('click')
    expect(wrapper.emitted('repeat')).toEqual([['demo-01']])
  })

  it('labels the stored total as unconfirmed when it was', async () => {
    const wrapper = await mountSuspended(OHistoryItem, {
      props: { entry: entry({ total: { amount: { amount: '64900', currency: 'KZT' }, confirmed: false }, calculatedAt: '2026-10-28T12:00:00' }) },
    })
    const text = wrapper.text().replace(/[\u00A0\u202F]/g, ' ')
    expect(text).toContain('Известная сумма:')
    expect(text).toContain('64 900 ₸')
    expect(text).toContain('Итог не подтверждён')
    expect(text).not.toContain('Полный итог')
  })
})

describe('OAssistantPanel', () => {
  it('is clearly marked P1, not connected, and offers no chat input or action', async () => {
    const wrapper = await mountSuspended(OAssistantPanel, {
      props: { facts: [{ label: 'Разница по полному итогу', value: 'B дешевле A на 1 300 ₸' }] },
    })
    const text = wrapper.text()
    expect(text).toContain('P1 · помощник не подключён')
    expect(text).toContain('реальные значения вашего расчёта')
    expect(text).toContain('Ничего не отправляет поставщикам')
    expect(text).toContain('B дешевле A на 1 300 ₸')
    expect(wrapper.findAll('button, input, textarea, a')).toHaveLength(0)
  })
})
