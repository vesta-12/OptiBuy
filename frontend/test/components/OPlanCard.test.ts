import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OPlanCard from '~/components/domain/OPlanCard.vue'
import type { CheckoutPlan } from '~/utils/api-types-procurement'
import { infeasible, money, part, plan, planLine, supplier } from '../utils/plan-fixtures'

const mountPlan = (value: CheckoutPlan, props: Record<string, unknown> = {}) =>
  mountSuspended(OPlanCard, { props: { plan: value, cart: null, selected: false, ...props } })

describe('OPlanCard', () => {
  it('names the plan and marks the recommended one', async () => {
    const wrapper = await mountPlan(plan({ kind: 'CHEAPEST' }), { recommended: true })
    expect(wrapper.get('h3').text()).toBe('Дешевле всего')
    expect(wrapper.text()).toContain('Рекомендуем')
    const other = await mountPlan(plan({ kind: 'MY_SUPPLIERS' }))
    expect(other.get('h3').text()).toBe('Только мои поставщики')
    expect(other.text()).not.toContain('Рекомендуем')
  })

  it('says «Нет допустимого варианта» with the reasons per line, and cannot be chosen', async () => {
    const wrapper = await mountPlan(infeasible('MY_SUPPLIERS'), { recommended: true })
    expect(wrapper.text()).toContain('Нет допустимого варианта')
    expect(wrapper.text()).toContain('Сметана 20 %:')
    expect(wrapper.text()).toContain('поставщика нет в «Моих поставщиках»; товара нет в наличии')
    expect(wrapper.text()).not.toContain('Рекомендуем')
    expect(wrapper.get('button').attributes('disabled')).toBeDefined()
  })

  it('shows an unconfirmed total as such, never as a known one', async () => {
    const wrapper = await mountPlan(plan({
      confirmed: false,
      totals: { goodsKnown: money('2800.00'), deliveryKnown: money('0.00'), total: null, overbuyLines: 0 },
      clarifications: [{ kind: 'DELIVERY_UNKNOWN', supplier: supplier('s-b', 'Поставщик Б'), offerId: null }],
    }))
    expect(wrapper.get('[data-testid="unconfirmed"]').text()).toContain('Итог не подтверждён — требует уточнения')
    expect(wrapper.text()).toContain('Уточнить стоимость доставки у Поставщик Б')
  })

  it('lists replacements by kind, overbuy per line, why and my suppliers', async () => {
    const wrapper = await mountPlan(plan({
      replacements: 2,
      totals: { goodsKnown: money('2800.00'), deliveryKnown: money('0.00'), total: money('2800.00'), overbuyLines: 1 },
      parts: [part([
        planLine({ change: 'ALTERNATIVE', name: 'Сметана 20 % 350 г', brand: 'Ферма Алатау' }),
        planLine({ offerId: 'o7', change: null, name: 'Молоко', brand: null, need: { value: '20', unit: 'L' }, purchased: { value: '24', unit: 'L' }, overbuy: { value: '4', unit: 'L' } }),
      ], 'Поставщик Б', { mine: true, why: ['MY_SUPPLIER', 'SAVES_DELIVERY'] })],
    }))
    const text = wrapper.text()
    expect(text).toContain('Что изменено: 2')
    expect(text).toContain('Альтернатива')
    expect(text).toContain('куплено 24 л, нужно 20 л, лишние 4 л')
    expect(text).toContain('из ваших поставщиков · позволяет обойтись меньшим числом доставок')
    expect(text).toContain('Мой поставщик')
  })

  it('keeps the excluded suppliers in a collapsed block with plain reasons', async () => {
    const wrapper = await mountPlan(plan({
      excluded: [{ supplier: supplier('s-c', 'Поставщик В'), reason: 'TOO_LATE_FOR_DATE' }],
    }))
    const details = wrapper.get('details')
    expect(details.attributes('open')).toBeUndefined()
    expect(details.text()).toContain('Почему не участвуют: 1')
    expect(details.text()).toContain('Поставщик В:')
    expect(details.text()).toContain('не успевает к желаемой дате')
  })

  it('does not call a difference «экономия»', async () => {
    const wrapper = await mountPlan(plan())
    expect(wrapper.text()).toContain('дешевле на')
    expect(wrapper.text().toLowerCase()).not.toContain('эконом')
  })

  it('reports the choice and is disabled while the calculation is stale', async () => {
    const wrapper = await mountPlan(plan())
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('select')).toHaveLength(1)
    const stale = await mountPlan(plan(), { disabled: true })
    expect(stale.get('button').attributes('disabled')).toBeDefined()
  })
})
