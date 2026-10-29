import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OImportPreview from '~/components/domain/OImportPreview.vue'
import type { MoneyValue } from '~/utils/format'
import type { ImportRow } from '~/utils/purchase-view'

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })
const flat = (html: string) =>
  html.replace(/<[^>]+>/g, ' ').replace(/&nbsp;|[\u00A0\u202F]/g, ' ').replace(/\s+/g, ' ').trim()

const row = (id: string, patch: Partial<ImportRow> = {}): ImportRow => ({
  id,
  line: Number(id.replace(/\D/g, '')) || 1,
  name: `Товар ${id}`,
  unit: 'l',
  pack: '12 × 1 л',
  price: kzt(7200),
  priceBasis: 'pack',
  status: 'ok',
  ...patch,
})

const many = (prefix: string, count: number, patch: Partial<ImportRow> = {}) =>
  Array.from({ length: count }, (_, index) => row(`${prefix}${index + 1}`, patch))

const publishButton = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) => {
  const found = wrapper.findAll('button').find(button => button.text().includes('Опубликовать'))
  if (!found) {
    throw new Error('No publish button')
  }
  return found
}

describe('OImportPreview', () => {
  it('publishes only OK rows: warnings and errors are excluded', async () => {
    const rows = [
      row('ok1'),
      row('warn1', { status: 'warning', message: 'Жирность отличается' }),
      row('err1', { status: 'error', message: 'Название не распознано' }),
      row('ok2'),
    ]
    const wrapper = await mountSuspended(OImportPreview, { props: { rows } })
    await publishButton(wrapper).trigger('click')

    const published = wrapper.emitted('publish')?.[0]?.[0] as ImportRow[]
    expect(published.map(item => item.id)).toEqual(['ok1', 'ok2'])
    expect(wrapper.emitted('publish')).toHaveLength(1)
  })

  it('disables publishing when nothing is OK and emits nothing', async () => {
    const wrapper = await mountSuspended(OImportPreview, {
      props: { rows: [row('err1', { status: 'error' }), row('warn1', { status: 'warning' })] },
    })
    const button = publishButton(wrapper)
    expect(button.attributes('disabled')).toBeDefined()
    await button.trigger('click')
    expect(wrapper.emitted('publish')).toBeUndefined()
    expect(wrapper.text()).toContain('Нет готовых строк для публикации')
  })

  it('does not publish an «ok» row that has no price: a missing price never becomes 0', async () => {
    const wrapper = await mountSuspended(OImportPreview, {
      props: { rows: [row('ok1', { price: null, priceBasis: null })] },
    })
    expect(wrapper.text()).toContain('Цена не указана')
    expect(flat(wrapper.html())).not.toMatch(/(^|\s)0 ₸/)
    expect(publishButton(wrapper).attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('Сомнительное соответствие')
  })

  it('summarizes the rows: 18 ready · 3 need a check · 2 with errors — not published', async () => {
    const rows = [
      ...many('ok', 18),
      ...many('warn', 3, { status: 'warning' }),
      ...many('err', 2, { status: 'error' }),
    ]
    const wrapper = await mountSuspended(OImportPreview, { props: { rows } })
    expect(wrapper.get('[role="status"]').text()).toBe('18 строк готовы · 3 требуют проверки · 2 с ошибками — не будут опубликованы')
    expect(publishButton(wrapper).text()).toContain('(18)')
  })

  it('uses singular and few forms in the summary', async () => {
    const wrapper = await mountSuspended(OImportPreview, {
      props: { rows: [row('ok1'), row('warn1', { status: 'warning' }), ...many('err', 1, { status: 'error' })] },
    })
    expect(wrapper.get('[role="status"]').text()).toBe('1 строка готова · 1 требует проверки · 1 с ошибкой — не будут опубликованы')

    const few = await mountSuspended(OImportPreview, { props: { rows: many('ok', 3) } })
    expect(few.get('[role="status"]').text()).toBe('3 строки готовы')
  })

  it('labels a price per pack and per unit, and flags a price with no stated basis', async () => {
    const rows = [
      row('box', { price: kzt(7200), priceBasis: 'pack' }),
      row('kg', { unit: 'kg', pack: '1 кг', price: kzt(9800), priceBasis: 'unit' }),
      row('unknown', { unit: 'pcs', price: kzt(1200), priceBasis: null, status: 'warning', message: 'За коробку или за штуку — не ясно' }),
    ]
    const wrapper = await mountSuspended(OImportPreview, { props: { rows } })
    const [box, kg, unknown] = wrapper.findAll('tbody tr').map(tr => flat(tr.html()))
    expect(box).toContain('7 200 ₸ за упаковку')
    expect(kg).toContain('9 800 ₸ за кг')
    expect(unknown).toContain('1 200 ₸')
    expect(unknown).toContain('За что цена — не указано')
    // the price itself carries no «за …» suffix: the basis is unknown, so it is not guessed
    expect(unknown).not.toMatch(/1 200 ₸ за /)
  })

  it('shows the message of a doubtful or failed row', async () => {
    const wrapper = await mountSuspended(OImportPreview, {
      props: {
        rows: [
          row('warn1', { status: 'warning', message: 'Жирность отличается' }),
          row('err1', { status: 'error', name: null, unit: null, pack: null, message: 'Название не распознано' }),
        ],
      },
    })
    const text = wrapper.text()
    expect(text).toContain('Сомнительное соответствие')
    expect(text).toContain('Жирность отличается')
    expect(text).toContain('Ошибка')
    expect(text).toContain('Название не распознано')
    expect(text).toContain('Не распознано')
  })

  it('shows a progress bar while parsing and offers no publishing yet', async () => {
    const wrapper = await mountSuspended(OImportPreview, { props: { rows: [], parsing: true, progress: 40 } })
    expect(wrapper.get('[role="progressbar"]').attributes('aria-valuenow')).toBe('40')
    expect(wrapper.text()).toContain('Разбираем файл')
    expect(wrapper.findAll('button')).toHaveLength(0)
  })

  it('says so when the file has no rows', async () => {
    const wrapper = await mountSuspended(OImportPreview, { props: { rows: [] } })
    expect(wrapper.text()).toContain('В файле не найдено строк')
    expect(publishButton(wrapper).attributes('disabled')).toBeDefined()
  })
})
