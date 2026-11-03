import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import ODescriptionList from '~/components/ui/ODescriptionList.vue'

const items = [
  { term: 'Минимальный заказ', value: '5 000 ₸' },
  { term: 'Доставка', value: null },
  { term: 'Срок поставки' },
  { term: 'Условия оплаты', value: '   ' },
]

describe('ODescriptionList', () => {
  it('renders a semantic dl with a dt/dd pair per item', async () => {
    const wrapper = await mountSuspended(ODescriptionList, { props: { items } })
    expect(wrapper.element.tagName).toBe('DL')
    expect(wrapper.findAll('dt').map(dt => dt.text())).toEqual(items.map(item => item.term))
    expect(wrapper.findAll('dd')).toHaveLength(items.length)
    expect(wrapper.findAll('dd')[0]!.text()).toBe('5 000 ₸')
  })

  it('shows «Неизвестно» for null, undefined and blank values — never empty and never 0', async () => {
    const wrapper = await mountSuspended(ODescriptionList, { props: { items } })
    const values = wrapper.findAll('dd').map(dd => dd.text())
    expect(values.slice(1)).toEqual(['Неизвестно', 'Неизвестно', 'Неизвестно'])
    expect(values.slice(1).join(' ')).not.toMatch(/\b0\b/)
    expect(wrapper.findAll('dd')[1]!.get('span').classes()).toContain('italic')
  })

  it('accepts custom unknown text', async () => {
    const wrapper = await mountSuspended(ODescriptionList, {
      props: { items: [{ term: 'Доставка', value: null }], unknownText: 'Уточните у поставщика' },
    })
    expect(wrapper.get('dd').text()).toBe('Уточните у поставщика')
  })

  it('renders the hint under the value', async () => {
    const wrapper = await mountSuspended(ODescriptionList, {
      props: { items: [{ term: 'Цена', value: '1 200 ₸', hint: 'Из прайса от 01.11' }] },
    })
    expect(wrapper.get('dd').text()).toContain('1 200 ₸')
    expect(wrapper.get('dd').text()).toContain('Из прайса от 01.11')
  })

  it('lets the value slot override rendering and passes item and index', async () => {
    const wrapper = await mountSuspended(ODescriptionList, {
      props: { items },
      slots: { value: ({ item, index }: { item: { term: string }, index: number }) => `#${index} ${item.term}` },
    })
    expect(wrapper.findAll('dd')[1]!.text()).toBe('#1 Доставка')
  })

  it('is two columns from sm in the inline layout and always stacked in the stacked layout', async () => {
    const inline = await mountSuspended(ODescriptionList, { props: { items } })
    const stacked = await mountSuspended(ODescriptionList, { props: { items, layout: 'stacked' } })
    expect(inline.get('dl > div').classes().join(' ')).toContain('sm:grid-cols')
    expect(stacked.get('dl > div').classes().join(' ')).not.toContain('sm:grid-cols')
  })
})
