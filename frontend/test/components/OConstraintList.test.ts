import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OConstraintList from '~/components/domain/OConstraintList.vue'
import type { ConstraintView } from '~/utils/catalog-view'

const filled: ConstraintView[] = [
  { key: 'deliveryAddress', value: 'Алматы, ул. Демонстрационная, 1 (демо)' },
  { key: 'deliveryDate', value: '2026-11-05' },
  { key: 'allowedSuppliers', value: ['Поставщик A (демо)', 'Поставщик C (демо)'] },
  { key: 'maxSuppliers', value: 2 },
  { key: 'requiredAttributes', value: ['Жирность 3,2%'] },
  { key: 'analogsAllowed', value: true },
  { key: 'overbuyAllowed', value: false },
]

const text = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) => wrapper.text().replace(/\s+/g, ' ')

describe('OConstraintList', () => {
  it('shows the values of a filled list without any warning', async () => {
    const content = text(await mountSuspended(OConstraintList, { props: { constraints: filled } }))
    expect(content).toContain('Алматы, ул. Демонстрационная, 1 (демо)')
    expect(content).toContain('5 ноября 2026')
    expect(content).toContain('Поставщик A (демо)')
    expect(content).toContain('Не больше 2')
    expect(content).toContain('Жирность 3,2%')
    expect(content).not.toContain('Не задано')
    expect(content).not.toContain('Нужно уточнить до расчёта')
  })

  it('flags a missing address and date as needing clarification before the calculation', async () => {
    const wrapper = await mountSuspended(OConstraintList, {
      props: {
        constraints: [
          { key: 'deliveryAddress', value: null },
          { key: 'deliveryDate', value: null },
          { key: 'allowedSuppliers', value: null },
          { key: 'maxSuppliers', value: null },
        ],
      },
    })
    const content = text(wrapper)
    expect(content.match(/Нужно уточнить до расчёта/g)).toHaveLength(2)
    expect(content.match(/Не задано/g)).toHaveLength(4)
  })

  it('reads an unset analogs/overbuy option as not allowed, never as consent', async () => {
    const wrapper = await mountSuspended(OConstraintList, {
      props: {
        constraints: [
          { key: 'analogsAllowed', value: null },
          { key: 'overbuyAllowed', value: null },
        ],
      },
    })
    const content = text(wrapper)
    expect(content).toContain('Не задано — по умолчанию не разрешены')
    expect(content).toContain('Не задано — по умолчанию не разрешён')
    expect(content).not.toContain('Нужно уточнить до расчёта')
  })

  it('shows explicit on and off states for the consent options', async () => {
    const content = text(await mountSuspended(OConstraintList, { props: { constraints: filled } }))
    expect(content).toContain('Разрешены')
    expect(content).toContain('Не разрешён')
  })

  it('has no edit actions unless editable', async () => {
    const wrapper = await mountSuspended(OConstraintList, { props: { constraints: filled } })
    expect(wrapper.find('button').exists()).toBe(false)
  })

  it('emits edit with the key of the row in editable mode', async () => {
    const wrapper = await mountSuspended(OConstraintList, { props: { constraints: filled, editable: true } })
    const buttons = wrapper.findAll('button')
    expect(buttons).toHaveLength(filled.length)
    expect(buttons[1]!.attributes('aria-label')).toBe('Изменить: Доставка до')

    await buttons[1]!.trigger('click')
    await buttons[6]!.trigger('click')
    expect(wrapper.emitted('edit')).toEqual([['deliveryDate'], ['overbuyAllowed']])
  })
})
