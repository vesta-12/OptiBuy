import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OEmptyState from '~/components/ui/OEmptyState.vue'

describe('OEmptyState', () => {
  it('uses the default copy of its kind', async () => {
    const wrapper = await mountSuspended(OEmptyState, { props: { kind: 'nothing-found' } })
    expect(wrapper.text()).toContain('Ничего не найдено')
  })

  it('lets explicit title and description win over the defaults', async () => {
    const wrapper = await mountSuspended(OEmptyState, {
      props: { kind: 'no-data', title: 'В закупке пока нет позиций', description: 'Добавьте товары из каталога.' },
    })
    expect(wrapper.text()).toContain('В закупке пока нет позиций')
    expect(wrapper.text()).toContain('Добавьте товары из каталога.')
    expect(wrapper.text()).not.toContain('Пока пусто')
  })

  it('offline never looks like success and is a status', async () => {
    const wrapper = await mountSuspended(OEmptyState, { props: { kind: 'offline' } })
    expect(wrapper.attributes('role')).toBe('status')
    expect(wrapper.text()).toContain('Нет соединения')
    expect(wrapper.html()).toContain('bg-warn-bg')
    expect(wrapper.html()).not.toContain('success')
  })

  it('announces errors with an error backdrop', async () => {
    const wrapper = await mountSuspended(OEmptyState, { props: { kind: 'error' } })
    expect(wrapper.attributes('role')).toBe('alert')
    expect(wrapper.html()).toContain('bg-error-bg')
  })

  it('stays silent for plain empty states', async () => {
    const wrapper = await mountSuspended(OEmptyState, { props: { kind: 'no-data' } })
    expect(wrapper.attributes('role')).toBeUndefined()
  })

  it('renders the actions slot only when given', async () => {
    const without = await mountSuspended(OEmptyState)
    expect(without.find('button').exists()).toBe(false)

    const withActions = await mountSuspended(OEmptyState, {
      slots: { actions: () => 'Повторить проверку' },
    })
    expect(withActions.text()).toContain('Повторить проверку')
  })

  it('keeps the icon decorative', async () => {
    const wrapper = await mountSuspended(OEmptyState, { props: { kind: 'offline' } })
    expect(wrapper.get('svg').attributes('aria-hidden')).toBe('true')
  })
})
