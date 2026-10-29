import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OPagination from '~/components/ui/OPagination.vue'

describe('OPagination', () => {
  it('shows a 1-based label for a 0-based page', async () => {
    const wrapper = await mountSuspended(OPagination, { props: { page: 0, size: 20, totalElements: 57 } })
    expect(wrapper.text()).toContain('Страница 1 из 3')
  })

  it('emits the 0-based page when going forward from page 0', async () => {
    const wrapper = await mountSuspended(OPagination, { props: { page: 0, size: 20, totalElements: 57 } })
    await wrapper.get('button[aria-label="Далее"]').trigger('click')
    expect(wrapper.emitted('update:page')?.[0]).toEqual([1])
  })

  it('emits the 0-based page when going back', async () => {
    const wrapper = await mountSuspended(OPagination, { props: { page: 2, size: 20, totalElements: 57 } })
    await wrapper.get('button[aria-label="Назад"]').trigger('click')
    expect(wrapper.emitted('update:page')?.[0]).toEqual([1])
  })

  it('maps a numbered page button to its 0-based index', async () => {
    const wrapper = await mountSuspended(OPagination, { props: { page: 0, size: 20, totalElements: 57 } })
    await wrapper.get('[aria-label="Страница 3 из 3"]').trigger('click')
    expect(wrapper.emitted('update:page')?.[0]).toEqual([2])
  })

  it('disables previous on the first page and next on the last', async () => {
    const first = await mountSuspended(OPagination, { props: { page: 0, size: 20, totalElements: 57 } })
    expect(first.get('button[aria-label="Назад"]').attributes('disabled')).toBeDefined()
    expect(first.get('button[aria-label="Далее"]').attributes('disabled')).toBeUndefined()

    const last = await mountSuspended(OPagination, { props: { page: 2, size: 20, totalElements: 57 } })
    expect(last.get('button[aria-label="Далее"]').attributes('disabled')).toBeDefined()
  })

  it('treats an empty result as a single page', async () => {
    const wrapper = await mountSuspended(OPagination, { props: { page: 0, size: 20, totalElements: 0 } })
    expect(wrapper.text()).toContain('Страница 1 из 1')
    expect(wrapper.get('button[aria-label="Далее"]').attributes('disabled')).toBeDefined()
  })
})
