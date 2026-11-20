import { afterEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import OProductModeration from '~/components/domain/OProductModeration.vue'
import type { AdminProduct, ProductMergeResult } from '~/utils/api-types-admin'
import type { Page } from '~/utils/api-types-supplier'
import queue from '../../../docs/api/fixtures/admin/products-list-unreviewed.json'
import merged from '../../../docs/api/fixtures/admin/product-merge.json'

const items = queue.body.items as unknown as AdminProduct[]
const page = (list: AdminProduct[]): Page<AdminProduct> => ({ items: list, page: 0, size: 20, totalElements: list.length, totalPages: 1 })

const verifiedTarget = { ...items[0]!, id: 'target-1', name: { ru: 'Брынза', kk: null }, brand: items[0]!.brand, displayName: undefined, reviewStatus: 'VERIFIED' as const, offersCount: 3 }

const makeApi = () => ({
  list: vi.fn(async (query: { reviewStatus?: string, q?: string }) => (query.reviewStatus === 'VERIFIED' ? page([verifiedTarget]) : page(items))),
  verify: vi.fn(async (_id: string) => items[0]!),
  merge: vi.fn(async (_id: string, _into: string, _version: number) => merged.body as unknown as ProductMergeResult),
})

const mountQueue = (api = makeApi()) =>
  mountSuspended(OProductModeration, { props: { api, categoryName: (id: string) => (id === items[0]!.categoryId ? 'Молочные продукты' : null), debounceMs: 20 }, attachTo: document.body })
type Mounted = Awaited<ReturnType<typeof mountQueue>>

const settle = async (ms = 60) => {
  await new Promise(resolve => setTimeout(resolve, ms))
  await flushPromises()
}
const button = (wrapper: Mounted, text: string) => {
  const found = wrapper.findAll('button').find(item => item.text().includes(text))
  if (!found) {
    throw new Error(`No button «${text}»`)
  }
  return found
}
const dialogButton = (text: string) => {
  const found = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find(item => item.textContent?.includes(text))
  if (!found) {
    throw new Error(`No dialog button «${text}»`)
  }
  return found
}

afterEach(() => {
  document.body.innerHTML = ''
})

describe('OProductModeration', () => {
  it('asks for the queue of unreviewed products, oldest first, and shows them', async () => {
    const api = makeApi()
    const wrapper = await mountQueue(api)
    await settle()
    expect(api.list).toHaveBeenCalledWith({ reviewStatus: 'UNREVIEWED', sort: 'createdAt', page: 0, size: 20 })
    const cards = wrapper.findAll('article')
    expect(cards).toHaveLength(items.length)
    // D-34: the brand is part of the shown name
    expect(cards[0]!.text()).toContain('Брынза фасованная «Алма Молоко»')
    expect(cards[0]!.text()).toContain('Молочные продукты')
    expect(cards[0]!.text()).toContain('Создал поставщик')
    expect(cards[0]!.text()).toContain('Предложений: 1')
  })

  it('shows an empty state when nothing waits for a decision', async () => {
    const api = makeApi()
    api.list.mockResolvedValue(page([]))
    const wrapper = await mountQueue(api)
    await settle()
    expect(wrapper.text()).toContain('Очередь пуста')
    expect(wrapper.findAll('article')).toHaveLength(0)
  })

  it('shows an error with a retry when the queue cannot be loaded', async () => {
    const api = makeApi()
    api.list.mockRejectedValueOnce(new Error('down'))
    const wrapper = await mountQueue(api)
    await settle()
    expect(wrapper.text()).toContain('Не удалось загрузить очередь товаров')
    await button(wrapper, 'Повторить').trigger('click')
    await settle()
    expect(wrapper.findAll('article')).toHaveLength(items.length)
  })

  it('«Отдельный товар» calls verify for that product and reloads the queue', async () => {
    const api = makeApi()
    const wrapper = await mountQueue(api)
    await settle()
    await wrapper.findAll('article')[0]!.findAll('button').find(item => item.text().includes('Отдельный товар'))!.trigger('click')
    await settle()
    expect(api.verify).toHaveBeenCalledTimes(1)
    expect(api.verify).toHaveBeenCalledWith(items[0]!.id)
    expect(api.list).toHaveBeenCalledTimes(2)
  })

  it('«Привязать к существующему» searches verified products and merges with the version of the source', async () => {
    const api = makeApi()
    const wrapper = await mountQueue(api)
    await settle()
    await wrapper.findAll('article')[0]!.findAll('button').find(item => item.text().includes('Привязать к существующему'))!.trigger('click')
    await settle(30)

    const search = document.querySelector<HTMLInputElement>('[role="dialog"] input[type="search"]')!
    search.value = 'брын'
    search.dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    expect(api.list).toHaveBeenLastCalledWith({ q: 'брын', reviewStatus: 'VERIFIED', size: 8, sort: 'name' })

    // the merge button waits for a choice
    expect(dialogButton('Привязать').disabled).toBe(true)
    const option = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="dialog"] ul button')).find(item => item.textContent?.includes('Брынза'))!
    option.click()
    await settle(10)
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('перейдут к товару «Брынза «Алма Молоко»»')

    dialogButton('Привязать').click()
    await settle()
    expect(api.merge).toHaveBeenCalledTimes(1)
    expect(api.merge).toHaveBeenCalledWith(items[0]!.id, 'target-1', items[0]!.version)
    // the queue is reloaded after the merge
    expect(api.list.mock.calls.filter(([query]) => query.reviewStatus === 'UNREVIEWED')).toHaveLength(2)
  })

  it('shows the reason in words when the merge is refused and reloads the stale queue', async () => {
    const api = makeApi()
    api.merge.mockRejectedValueOnce(Object.assign(new Error('conflict'), { status: 409, data: { status: 409, code: 'CONCURRENT_MODIFICATION', title: 'Conflict' } }))
    const wrapper = await mountQueue(api)
    await settle()
    await wrapper.findAll('article')[0]!.findAll('button').find(item => item.text().includes('Привязать к существующему'))!.trigger('click')
    await settle(30)
    const search = document.querySelector<HTMLInputElement>('[role="dialog"] input[type="search"]')!
    search.value = 'брын'
    search.dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    Array.from(document.querySelectorAll<HTMLButtonElement>('[role="dialog"] ul button')).find(item => item.textContent?.includes('Брынза'))!.click()
    await settle(10)
    dialogButton('Привязать').click()
    await settle()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('Товар уже изменили')
    expect(api.list.mock.calls.filter(([query]) => query.reviewStatus === 'UNREVIEWED')).toHaveLength(2)
  })
  const pickTarget = async (api: ReturnType<typeof makeApi>) => {
    const wrapper = await mountQueue(api)
    await settle()
    await wrapper.findAll('article')[0]!.findAll('button').find(item => item.text().includes('Привязать к существующему'))!.trigger('click')
    await settle(30)
    const search = document.querySelector<HTMLInputElement>('[role="dialog"] input[type="search"]')!
    search.value = 'брын'
    search.dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    Array.from(document.querySelectorAll<HTMLButtonElement>('[role="dialog"] ul button')).find(item => item.textContent?.includes('Брынза'))!.click()
    await settle(10)
    return wrapper
  }

  it('shows both brands side by side and warns when they differ, but lets the server decide (D-34)', async () => {
    const api = makeApi()
    api.list.mockImplementation(async (query: { reviewStatus?: string }) => (query.reviewStatus === 'VERIFIED' ? page([{ ...verifiedTarget, brand: 'Простоквашино' }]) : page(items)))
    await pickTarget(api)
    const brands = document.querySelector('[data-testid="merge-brands"]')!.textContent!
    expect(brands).toContain('Алма Молоко')
    expect(brands).toContain('Простоквашино')
    expect(document.querySelector('[data-testid="merge-brand-warning"]')!.textContent).toContain('Бренды разные — это разные товары')
    expect(dialogButton('Привязать').disabled).toBe(false)
  })

  it('does not warn when the brands are the same', async () => {
    await pickTarget(makeApi())
    expect(document.querySelector('[data-testid="merge-brands"]')).not.toBeNull()
    expect(document.querySelector('[data-testid="merge-brand-warning"]')).toBeNull()
  })

  it('explains 409 BRAND_MISMATCH in words and keeps the queue as it is', async () => {
    const api = makeApi()
    api.merge.mockRejectedValueOnce(Object.assign(new Error('conflict'), { status: 409, data: { status: 409, code: 'BRAND_MISMATCH', title: 'Conflict' } }))
    await pickTarget(api)
    dialogButton('Привязать').click()
    await settle()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('Бренды разные — это разные товары. Отметьте товар как отдельный.')
    expect(api.list.mock.calls.filter(([query]) => query.reviewStatus === 'UNREVIEWED')).toHaveLength(1)
  })
})
