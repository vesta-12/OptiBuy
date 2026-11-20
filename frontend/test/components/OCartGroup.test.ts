import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OCartGroup from '~/components/domain/OCartGroup.vue'
import type { CartGroup, CartLine } from '~/utils/api-types-procurement'
import { money, supplier } from '../utils/plan-fixtures'

const line = (overrides: Partial<CartLine> = {}): CartLine => ({
  offerId: 'o1',
  product: { id: 'p1', name: 'Молоко 3,2 %', brand: 'Ферма', imageUrl: null },
  supplier: supplier('s1', 'Поставщик А'),
  saleUnit: { kind: 'PACK', label: 'Ящик 12 × 1 л' },
  unitPrice: money('4800.00'),
  quantity: '2',
  lineTotal: money('9600.00'),
  availability: 'CONFIRMED',
  priceStatus: 'CONFIRMED_BY_SUPPLIER',
  problem: null,
  locked: false,
  need: { value: '24', unit: 'L' },
  addedAt: '2026-11-20T09:00:00Z',
  ...overrides,
})

const group = (lines: CartLine[]): CartGroup => ({
  supplier: supplier('s1', 'Поставщик А'),
  lines,
  goodsTotal: money('9600.00'),
  delivery: { kind: 'FREE' },
  minimumOrder: { rule: { kind: 'NONE' }, met: 'YES', shortfall: null },
  total: money('9600.00'),
})

const mountGroup = (lines: CartLine[], props: Record<string, unknown> = {}) =>
  mountSuspended(OCartGroup, { props: { group: group(lines), quantityOf: () => 2, ...props } })

describe('OCartGroup: need and «Только этот товар» (D-35)', () => {
  it('shows the need of the line in the base unit', async () => {
    const wrapper = await mountGroup([line()])
    expect(wrapper.text()).toContain('Потребность: 24 л')
  })

  it('shows no need when the server does not know it', async () => {
    const wrapper = await mountGroup([line({ need: null })])
    expect(wrapper.text()).not.toContain('Потребность')
  })

  it('reports the lock switch of a line', async () => {
    const wrapper = await mountGroup([line()])
    const box = wrapper.get('[role="checkbox"]')
    expect(box.attributes('aria-checked')).toBe('false')
    expect(wrapper.text()).toContain('Только этот товар')
    await box.trigger('click')
    expect(wrapper.emitted('update:locked')?.at(-1)).toEqual(['o1', true])
  })

  it('shows a locked line as locked and has no switch in a read-only cart', async () => {
    const editable = await mountGroup([line({ locked: true })])
    expect(editable.get('[role="checkbox"]').attributes('aria-checked')).toBe('true')
    const readonly = await mountGroup([line({ locked: true })], { readonly: true })
    expect(readonly.find('[role="checkbox"]').exists()).toBe(false)
    expect(readonly.text()).toContain('Только этот товар')
  })
})
