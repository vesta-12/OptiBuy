import { afterEach, describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { nextTick } from 'vue'
import OPriceImportFlow from '~/components/domain/OPriceImportFlow.vue'
import {
  applyRowPatch,
  demoImport,
  demoImportRows,
  isPublishable,
  summarizeRows,
  type ColumnMapping,
  type ImportRow,
  type MappingUpdate,
  type PriceImport,
} from '~/mocks/imports'

// Dialogs (Reka) render into a portal on document.body.
const flush = async () => {
  await nextTick()
  await new Promise(resolve => setTimeout(resolve, 0))
}

type Wrapper = Awaited<ReturnType<typeof mountSuspended>>

const mountFlow = (priceImport: PriceImport, rows: ImportRow[] = demoImportRows(), target: 'SUPPLIER_PUBLIC' | 'CAFE_PRIVATE' = 'SUPPLIER_PUBLIC') =>
  mountSuspended(OPriceImportFlow, { props: { target, priceImport, rows }, attachTo: document.body })

const reviewImport = (): PriceImport => ({ ...demoImport(), status: 'READY_FOR_REVIEW' })

const buttonByText = (wrapper: Wrapper, text: string) => {
  const found = wrapper.findAll('button').find(button => button.text().includes(text))
  if (!found) {
    throw new Error(`No button «${text}»`)
  }
  return found
}

// Buttons inside the open dialog only: the page itself may have a button with the same words.
const documentButton = (text: string) => {
  const found = Array.from(document.querySelectorAll('[role="dialog"] button')).find(button => button.textContent?.includes(text))
  if (!found) {
    throw new Error(`No dialog button «${text}»`)
  }
  return found
}

const flat = (text: string) => text.replace(/[\u00A0\u202F]/g, ' ').replace(/\s+/g, ' ')

describe('row rules (server imitation)', () => {
  it('splits the demo import into valid, warning, error and excluded rows', () => {
    const summary = summarizeRows(demoImportRows())
    expect(summary).toMatchObject({ total: 12, valid: 5, warnings: 3, errors: 3, excluded: 1, publishable: 5 })
  })

  it('never turns a missing price into zero: the row stays an error', () => {
    const row = demoImportRows().find(item => item.id === 'ir-8')!
    expect(row.status).toBe('ERROR')
    expect(row.parsed.price).toBeNull()
    expect(isPublishable(row)).toBe(false)
  })

  it('accepting a missing price as «по запросу» gives a warning with an unknown amount, not 0', () => {
    const row = demoImportRows().find(item => item.id === 'ir-8')!
    const next = applyRowPatch(row, { parsed: { price: { amount: null, per: 'PACK' } } })
    expect(next.status).toBe('WARNING')
    expect(next.parsed.price?.amount).toBeNull()
    expect(isPublishable({ ...next, acknowledged: true })).toBe(true)
  })

  it('a box price without a basis is not publishable even when acknowledged', () => {
    const row = demoImportRows().find(item => item.id === 'ir-5')!
    expect(row.status).toBe('WARNING')
    expect(row.issues.map(issue => issue.code)).toContain('PRICE_BASIS_AMBIGUOUS')
    expect(isPublishable({ ...row, acknowledged: true })).toBe(false)
  })

  it('fixing the basis makes the row valid', () => {
    const row = demoImportRows().find(item => item.id === 'ir-5')!
    const next = applyRowPatch(row, { parsed: { price: { amount: row.parsed.price!.amount, per: 'PACK' } } })
    expect(next.status).toBe('VALID')
  })

  it('an unparsed pack is an error until it is fixed', () => {
    const row = demoImportRows().find(item => item.id === 'ir-9')!
    expect(row.status).toBe('ERROR')
    expect(row.issues.map(issue => issue.code)).toContain('PACK_UNPARSED')
    const fixed = applyRowPatch(row, { parsed: { pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '19', unit: 'L' } } } })
    expect(fixed.status).toBe('VALID')
  })
})

describe('OPriceImportFlow', () => {
  afterEach(() => {
    document.body.replaceChildren()
  })

  it('starts at the column step with the suggested mapping and shows the four steps', async () => {
    const wrapper = await mountFlow(demoImport())
    const text = flat(wrapper.text())
    for (const label of ['Файл', 'Колонки', 'Проверка строк', 'Публикация']) {
      expect(text).toContain(label)
    }
    expect(text).toContain('Какая колонка что значит')
    expect(text).toContain('Колонки подобраны автоматически')
    expect(text).toContain('Примеры: Молоко 3,2% 1л')
  })

  it('confirming the columns emits the mapping and opens the row review', async () => {
    const wrapper = await mountFlow(demoImport())
    await buttonByText(wrapper, 'Подтвердить колонки').trigger('click')
    await flush()

    const update = wrapper.emitted('update:mapping')?.[0]?.[0] as MappingUpdate
    const mapping: ColumnMapping = update.mapping
    expect(mapping).toMatchObject({ title: 1, price: 3, pricePer: 4, sku: 0, brand: 5, category: 6, packText: 2, availability: 7 })
    expect(flat(wrapper.text())).toContain('Правила публикации')
  })

  it('does not continue without the required columns', async () => {
    const wrapper = await mountFlow({ ...demoImport(), mapping: null })
    await buttonByText(wrapper, 'Подтвердить колонки').trigger('click')
    await flush()

    expect(wrapper.emitted('update:mapping')).toBeUndefined()
    const text = flat(wrapper.text())
    expect(text).toContain('Выберите колонку с названием')
    expect(text).toContain('Выберите колонку с ценой')
    expect(text).toContain('Укажите, за что цена')
  })

  it('shows rules, counts per status and never prints a zero price for a missing one', async () => {
    const wrapper = await mountFlow(reviewImport())
    const text = flat(wrapper.text())
    expect(text).toContain('Пропущенная цена не становится нулём')
    expect(text).toContain('Цена за упаковку не становится ценой за единицу')
    expect(text).toContain('Готово: 5')
    expect(text).toContain('Проверить: 3')
    expect(text).toContain('Ошибки: 3')
    expect(text).toContain('Исключено: 1')
    expect(text).toContain('Цена не указана')
    expect(text).not.toMatch(/(^|\s)0\s?₸/)
  })

  it('publishes only valid rows: warnings, errors and excluded rows stay out', async () => {
    const wrapper = await mountFlow(reviewImport())
    await buttonByText(wrapper, 'К публикации').trigger('click')
    await flush()
    expect(flat(wrapper.text())).toContain('Публикация')

    await buttonByText(wrapper, 'Опубликовать (5)').trigger('click')
    await flush()
    expect(wrapper.emitted('publish')).toBeUndefined()
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('Опубликовать строк: 5?')

    documentButton('Опубликовать').click()
    await flush()

    const ids = wrapper.emitted('publish')?.[0]?.[0] as string[]
    expect(ids).toHaveLength(5)
    expect(ids).toEqual(expect.arrayContaining(['ir-1', 'ir-2', 'ir-3', 'ir-4', 'ir-12']))
    for (const skippedId of ['ir-5', 'ir-6', 'ir-7', 'ir-8', 'ir-9', 'ir-10', 'ir-11']) {
      expect(ids).not.toContain(skippedId)
    }
    expect(flat(wrapper.text())).toContain('Импорт опубликован')
  })

  it('accepting warnings in bulk publishes uncertain matches but not an unclear price basis', async () => {
    const wrapper = await mountFlow(reviewImport())

    await wrapper.findAll('[role="tab"]').find(tab => tab.text().includes('Проверить'))!.trigger('mousedown', { button: 0 })
    await flush()
    const tabText = flat(wrapper.text())
    expect(tabText).toContain('Молоко 2,5% 1 л')

    await wrapper.findAll('[role="checkbox"]')[0]!.trigger('click')
    await flush()
    await buttonByText(wrapper, 'Принять предупреждения').trigger('click')
    await flush()

    await buttonByText(wrapper, 'К публикации').trigger('click')
    await flush()
    // 5 valid + 2 uncertain matches; the row with an unclear price basis is still out.
    expect(flat(wrapper.text())).toContain('Неясно, за что цена')
    await buttonByText(wrapper, 'Опубликовать (7)').trigger('click')
    await flush()
    documentButton('Опубликовать').click()
    await flush()

    const ids = wrapper.emitted('publish')?.[0]?.[0] as string[]
    expect(ids).toHaveLength(7)
    expect(ids).toEqual(expect.arrayContaining(['ir-6', 'ir-7']))
    expect(ids).not.toContain('ir-5')
  })

  it('emits a row change when a row is excluded in bulk', async () => {
    const wrapper = await mountFlow(reviewImport())
    await wrapper.findAll('[role="tab"]').find(tab => tab.text().includes('Ошибки'))!.trigger('mousedown', { button: 0 })
    await flush()

    await wrapper.findAll('[role="checkbox"]')[0]!.trigger('click')
    await flush()
    await buttonByText(wrapper, 'Исключить').trigger('click')
    await flush()

    const changes = (wrapper.emitted('update:row') ?? []).map(call => call[0] as { rowId: string, patch: { action?: string } })
    expect(changes.map(change => change.rowId).sort()).toEqual(['ir-10', 'ir-8', 'ir-9'])
    expect(changes.every(change => change.patch.action === 'SKIP')).toBe(true)
  })

  it('says whose price list it is: the cafe flow keeps the result private', async () => {
    const wrapper = await mountFlow({ ...reviewImport(), target: 'CAFE_PRIVATE' }, demoImportRows(), 'CAFE_PRIVATE')
    await buttonByText(wrapper, 'К публикации').trigger('click')
    await flush()
    const text = flat(wrapper.text())
    expect(text).toContain('личный прайс вашего кафе')
    expect(text).not.toContain('после подтверждения компании')
  })

  it('offers nothing to publish when no row is ready', async () => {
    const rows = demoImportRows().map(row => applyRowPatch(row, { action: 'SKIP' }))
    const wrapper = await mountFlow(reviewImport(), rows)
    await buttonByText(wrapper, 'К публикации').trigger('click')
    await flush()
    expect(flat(wrapper.text())).toContain('Публиковать нечего')
    expect(buttonByText(wrapper, 'Опубликовать (0)').attributes('disabled')).toBeDefined()
  })

  it('emits cancel only after confirmation', async () => {
    const wrapper = await mountFlow(demoImport())
    await buttonByText(wrapper, 'Отменить импорт').trigger('click')
    await flush()
    expect(wrapper.emitted('cancel')).toBeUndefined()
    documentButton('Отменить импорт').click()
    await flush()
    expect(wrapper.emitted('cancel')).toHaveLength(1)
  })
})
