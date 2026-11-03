import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OStepper from '~/components/ui/OStepper.vue'

const steps = [
  { id: 'need', label: 'Потребность' },
  { id: 'suppliers', label: 'Поставщики', description: 'Кто может привезти' },
  { id: 'compare', label: 'Сравнение' },
  { id: 'requests', label: 'Запросы' },
]

const normalize = (text: string) => text.replace(/\s+/g, ' ').trim()

describe('OStepper', () => {
  it('marks only the current step with aria-current="step"', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'suppliers' } })
    const items = wrapper.findAll('ol > li')
    expect(items).toHaveLength(4)
    expect(items.map(li => li.attributes('aria-current'))).toEqual([undefined, 'step', undefined, undefined])
  })

  it('treats steps before the current one as completed by default, with a check and a screen-reader word', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'compare' } })
    const items = wrapper.findAll('ol > li')
    expect(items[0]!.find('svg').exists()).toBe(true)
    expect(items[1]!.find('svg').exists()).toBe(true)
    expect(items[0]!.text()).toContain('пройден')
    expect(items[2]!.find('svg').exists()).toBe(false)
    expect(items[3]!.text()).not.toContain('пройден')
  })

  it('uses the explicit completed list when given', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'need', completed: ['requests'] } })
    const items = wrapper.findAll('ol > li')
    expect(items[3]!.text()).toContain('пройден')
    expect(items[1]!.text()).not.toContain('пройден')
  })

  it('numbers upcoming steps and shows descriptions', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'need' } })
    const items = wrapper.findAll('ol > li')
    expect(items[2]!.text()).toContain('3')
    expect(items[1]!.text()).toContain('Кто может привезти')
  })

  it('renders the compact mobile line «Шаг 2 из 4 · Поставщики» with a progress bar', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'suppliers' } })
    const mobile = wrapper.get('div.md\\:hidden')
    expect(normalize(mobile.get('p').text())).toBe('Шаг 2 из 4 · Поставщики')
    expect(mobile.get('[aria-hidden="true"]').find('[role="progressbar"]').exists()).toBe(true)
  })

  it('renders no mobile line when the current id is unknown', async () => {
    const wrapper = await mountSuspended(OStepper, { props: { steps, current: 'nope' } })
    expect(wrapper.find('div.md\\:hidden').exists()).toBe(false)
    expect(wrapper.findAll('ol > li').some(li => li.attributes('aria-current'))).toBe(false)
  })
})
