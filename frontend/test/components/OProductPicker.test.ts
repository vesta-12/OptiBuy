import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import OProductPicker from '~/components/domain/OProductPicker.vue'
import type { FileRef, SupplierProductPick } from '~/utils/api-types-supplier'
import type { ProductDetail } from '~/utils/api-types-catalog'
import productCreate from '../../../docs/api/fixtures/supplier/product-create.json'

const CATEGORY = '0192f0a0-7c3e-7a10-8b11-000000000312'
const categories = [{ id: CATEGORY, name: 'Овощи' }, { id: 'cat-2', name: 'Молочные продукты' }]

const verified: SupplierProductPick = { id: 'p1', name: 'Сметана 20 %', brand: 'Простоквашино', categoryId: 'cat-2', baseUnit: 'KG', imageUrl: '/api/files/f1/content', reviewStatus: 'VERIFIED' }
const waiting: SupplierProductPick = { id: 'p2', name: 'Сметана домашняя', brand: null, categoryId: 'cat-2', baseUnit: 'KG', imageUrl: null, reviewStatus: 'UNREVIEWED' }

const fileRef: FileRef = { id: 'file-1', name: 'p.webp', contentType: 'image/webp', size: 100, purpose: 'PRODUCT_IMAGE', status: 'READY', uploadedAt: '2026-11-19T08:00:00Z' }

const makeApi = () => ({
  search: vi.fn(async (_query: { q: string }) => [verified, waiting]),
  create: vi.fn(async (_input: unknown) => productCreate.body as unknown as ProductDetail),
  uploadProductImage: vi.fn(async (_file: File) => fileRef),
})

const mountPicker = (api = makeApi()) =>
  mountSuspended(OProductPicker, { props: { api, categories, debounceMs: 30, prepareImage: async (file: File) => file } })
type Mounted = Awaited<ReturnType<typeof mountPicker>>

const typeQuery = async (wrapper: Mounted, text: string) => {
  await wrapper.get('input[type="search"]').setValue(text)
}
const settle = async (ms = 80) => {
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

beforeEach(() => {
  URL.createObjectURL = vi.fn(() => 'blob:preview')
  URL.revokeObjectURL = vi.fn()
})
afterEach(() => {
  vi.restoreAllMocks()
})

describe('OProductPicker: search', () => {
  it('does not search for fewer than 2 characters and says how many are needed', async () => {
    const api = makeApi()
    const wrapper = await mountPicker(api)
    await typeQuery(wrapper, 'с')
    await settle()
    expect(api.search).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('минимум 2 символа')
  })

  it('waits for the pause in typing and sends one request with the last text', async () => {
    const api = makeApi()
    const wrapper = await mountPicker(api)
    await typeQuery(wrapper, 'см')
    await typeQuery(wrapper, 'сме')
    await typeQuery(wrapper, 'смет')
    expect(api.search).not.toHaveBeenCalled()
    await settle()
    expect(api.search).toHaveBeenCalledTimes(1)
    expect(api.search).toHaveBeenCalledWith({ q: 'смет' })
  })

  it('shows photo rows with name, brand, category and a moderation badge for an unreviewed product', async () => {
    const wrapper = await mountPicker()
    await typeQuery(wrapper, 'смет')
    await settle()
    const rows = wrapper.findAll('ul[aria-label="Найденные товары"] > li')
    expect(rows).toHaveLength(2)
    expect(rows[0]!.text()).toContain('Сметана 20 %')
    expect(rows[0]!.text()).toContain('Простоквашино · Молочные продукты')
    expect(rows[0]!.find('img').attributes('src')).toBe('/api/files/f1/content')
    expect(rows[0]!.text()).not.toContain('На модерации')
    expect(rows[1]!.text()).toContain('На модерации')
  })

  it('emits the chosen product', async () => {
    const wrapper = await mountPicker()
    await typeQuery(wrapper, 'смет')
    await settle()
    await wrapper.findAll('ul[aria-label="Найденные товары"] button')[1]!.trigger('click')
    expect(wrapper.emitted('select')![0]).toEqual([waiting])
  })

  it('says nothing was found and keeps «создать новый» within reach', async () => {
    const api = makeApi()
    api.search.mockResolvedValueOnce([])
    const wrapper = await mountPicker(api)
    await typeQuery(wrapper, 'зелень')
    await settle()
    expect(wrapper.text()).toContain('«зелень» ничего не найдено')
    expect(button(wrapper, 'создать новый').exists()).toBe(true)
  })

  it('shows a retry when the search fails', async () => {
    const api = makeApi()
    api.search.mockRejectedValueOnce(new Error('network'))
    const wrapper = await mountPicker(api)
    await typeQuery(wrapper, 'смет')
    await settle()
    expect(wrapper.text()).toContain('Не удалось выполнить поиск')
    await button(wrapper, 'Повторить').trigger('click')
    await settle(10)
    expect(api.search).toHaveBeenCalledTimes(2)
    expect(wrapper.findAll('ul[aria-label="Найденные товары"] > li')).toHaveLength(2)
  })
})

describe('OProductPicker: new product', () => {
  const openCreate = async (wrapper: Mounted) => {
    await button(wrapper, 'создать новый').trigger('click')
    await flushPromises()
  }

  it('opens the form with the typed text as the name and explains the moderation', async () => {
    const wrapper = await mountPicker()
    await typeQuery(wrapper, 'Микрозелень')
    await settle()
    await openCreate(wrapper)
    expect(wrapper.text()).toContain('Новый товар проверит оператор')
    expect(wrapper.text()).toContain('после решения модератора')
    expect((wrapper.get('input[name="name"], #product-create-form input').element as HTMLInputElement).value).toBe('Микрозелень')
    // required fields are marked
    expect(wrapper.findAll('form label').filter(label => label.text().includes('*')).length).toBeGreaterThanOrEqual(4)
  })

  it('does not create a product without a category and a photo: one error per missing required field', async () => {
    const api = makeApi()
    const wrapper = await mountPicker(api)
    await openCreate(wrapper)
    await wrapper.get('form').trigger('submit')
    await settle(10)
    expect(api.create).not.toHaveBeenCalled()
    const text = wrapper.text()
    expect(text).toContain('Введите название товара')
    expect(text).toContain('Выберите категорию')
    expect(text).toContain('Загрузите фото товара')
  })

  it('uploads the photo, creates the product with its file id and moves on with the new product', async () => {
    const api = makeApi()
    const wrapper = await mountPicker(api)
    await typeQuery(wrapper, 'Микрозелень, смесь')
    await settle()
    await openCreate(wrapper)

    const file = new File(['x'], 'photo.png', { type: 'image/png' })
    const input = wrapper.get('input[type="file"]')
    Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
    await input.trigger('change')
    await settle(10)
    expect(api.uploadProductImage).toHaveBeenCalledWith(file)

    // The category select is a Reka listbox; the form is driven through its keyboard path.
    const trigger = wrapper.get('form [role="combobox"]')
    await trigger.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    const option = Array.from(document.querySelectorAll<HTMLElement>('[role="option"]')).find(item => item.textContent?.includes('Овощи'))
    expect(option).toBeTruthy()
    option!.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, pointerType: 'mouse' }))
    option!.click()
    await settle(10)

    await wrapper.get('form').trigger('submit')
    await settle(20)

    expect(api.create).toHaveBeenCalledTimes(1)
    expect(api.create.mock.calls[0]![0]).toEqual({
      name: { ru: 'Микрозелень, смесь', kk: null },
      categoryId: CATEGORY,
      brand: null,
      baseUnit: 'KG',
      imageFileId: 'file-1',
    })
    const picked = wrapper.emitted('select')![0]![0] as SupplierProductPick
    expect(picked).toMatchObject({ id: '0192f0a0-7c3e-7a10-8b11-0000000003a1', reviewStatus: 'UNREVIEWED' })
  })
})
