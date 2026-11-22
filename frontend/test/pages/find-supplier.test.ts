import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { ApiError } from '../../app/utils/api-client'
import type { SourcingRequest } from '../../app/utils/api-types-sourcing'
import FindSupplier from '~/pages/catalog/find-supplier.vue'

const api = vi.hoisted(() => ({
  createRequest: vi.fn(),
  getRequest: vi.fn(),
  markContacted: vi.fn(),
}))
// The page reads its route from the mocked `useRoute`: navigating for real would run the global cabinet middleware (full session).
const nav = vi.hoisted(() => ({ query: {} as Record<string, string> }))

mockNuxtImport('useRoute', () => () => ({
  get query() {
    return nav.query
  },
  path: '/catalog/find-supplier',
}))

mockNuxtImport('useSourcing', () => () => api)
mockNuxtImport('useSession', () => () => ({
  activeMembership: { value: { organizationId: 'org-1' } },
  can: () => true,
}))

const candidate = (over: Record<string, unknown> = {}) => ({
  id: 'c-1',
  name: 'Молочный двор',
  address: 'Алматы, ул. Абая 1',
  source: 'TWOGIS',
  sourceUrl: 'https://2gis.kz/almaty/firm/1',
  reasons: ['Рубрика 2ГИС: Молочная продукция оптом'],
  contacts: [
    { channel: 'WHATSAPP', value: '+77011234567', display: '+7 701 123 45 67', derived: true },
    { channel: 'EMAIL', value: 'sales@milk.kz', display: 'sales@milk.kz', derived: false },
    { channel: 'PHONE', value: '+77011234567', display: '+7 701 123 45 67', derived: false },
  ],
  contactedChannels: [],
  ...over,
})

const request = (over: Partial<SourcingRequest> = {}): SourcingRequest => ({
  id: 'r-1',
  query: 'сливки 33 %',
  quantity: null,
  note: null,
  category: { id: 'cat-1', name: 'Молочные продукты' },
  message: 'Здравствуйте! Ищем сливки 33 %.',
  candidates: [candidate()] as never,
  createdAt: '2026-11-22T10:00:00Z',
  ...over,
})

const problem = (status: number, code: string) =>
  new ApiError({ status, code, message: code, problem: null, requestId: 'req-1' })

const mountOpened = async () => {
  api.getRequest.mockResolvedValue(request())
  nav.query = { request: 'r-1' }
  const wrapper = await mountSuspended(FindSupplier, { attachTo: document.body })
  await flushPromises()
  return wrapper
}

describe('find-supplier page', { timeout: 30_000 }, () => {
  beforeEach(() => {
    vi.resetAllMocks()
    nav.query = {}
  })

  it('renders the candidates, the category and the honest notes', async () => {
    const wrapper = await mountOpened()
    const text = wrapper.text()
    expect(text).toContain('Молочный двор')
    expect(text).toContain('Похоже на категорию: Молочные продукты')
    expect(text).toContain('2ГИС')
    expect(text).toContain('Возможно, есть WhatsApp')
    expect(text).toContain('не проверены платформой')
    expect(text).toContain('без названия вашего заведения')
    expect(wrapper.find('a[href^="tel:"]').exists()).toBe(true)
  })

  it('opens wa.me with the EDITED text, then marks the contact; the badge comes from the server', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    api.markContacted.mockResolvedValue(candidate({ contactedChannels: ['WHATSAPP'] }))
    const wrapper = await mountOpened()

    await wrapper.findAll('textarea')[1]!.setValue('Нужны сливки, 20 л в неделю')
    const button = wrapper.findAll('button').find(item => item.text().includes('WhatsApp'))!
    await button.trigger('click')

    expect(open).toHaveBeenCalledTimes(1)
    const url = String(open.mock.calls[0]![0])
    expect(url.startsWith('https://wa.me/77011234567?text=')).toBe(true)
    expect(new URL(url).searchParams.get('text')).toBe('Нужны сливки, 20 л в неделю')
    expect(api.markContacted).toHaveBeenCalledWith('org-1', 'r-1', 'c-1', 'WHATSAPP')
    await flushPromises()
    expect(wrapper.text()).toContain('Вы написали: WhatsApp')
    open.mockRestore()
  })

  it('does not claim anything when marking fails; the link has been opened anyway', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    api.markContacted.mockRejectedValue(problem(500, 'INTERNAL_ERROR'))
    const wrapper = await mountOpened()
    await wrapper.findAll('button').find(item => item.text().includes('WhatsApp'))!.trigger('click')
    await flushPromises()
    expect(open).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).not.toContain('Вы написали')
    open.mockRestore()
  })

  it('shows «Поиск поставщиков пока не подключён» on 503 SOURCING_UNAVAILABLE', async () => {
    api.createRequest.mockRejectedValue(problem(503, 'SOURCING_UNAVAILABLE'))
    nav.query = { q: 'сливки' }
    const wrapper = await mountSuspended(FindSupplier, { attachTo: document.body })
    await flushPromises()
    expect((wrapper.get('input').element as HTMLInputElement).value).toBe('сливки')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.createRequest).toHaveBeenCalledWith('org-1', { query: 'сливки' })
    expect(wrapper.text()).toContain('Поиск поставщиков пока не подключён')
  })

  it('shows the empty state when no candidates were found', async () => {
    api.getRequest.mockResolvedValue(request({ candidates: [] }))
    nav.query = { request: 'r-1' }
    const wrapper = await mountSuspended(FindSupplier, { attachTo: document.body })
    await flushPromises()
    expect(wrapper.text()).toContain('Не нашли поставщиков по этому запросу')
  })
})
