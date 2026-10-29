import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import ODocumentItem from '~/components/domain/ODocumentItem.vue'
import type { DocumentView } from '~/utils/catalog-view'

const base: DocumentView = {
  id: 'd1',
  title: 'Документ на молочную продукцию (демо)',
  fileType: 'pdf',
  status: 'provided',
  visibility: 'public',
  available: true,
}

const mountItem = (document: Partial<DocumentView> = {}) =>
  mountSuspended(ODocumentItem, { props: { document: { ...base, ...document } } })

describe('ODocumentItem', () => {
  it('shows a provided document as provided, not verified', async () => {
    const wrapper = await mountItem({ status: 'provided', source: 'загружено поставщиком' })
    expect(wrapper.text()).toContain('Предоставлено поставщиком')
    expect(wrapper.text()).toContain('Подлинность не проверена')
    expect(wrapper.text()).not.toContain('Проверено по источнику')
  })

  it('shows the verified state only for a verified document, with its source', async () => {
    const wrapper = await mountItem({ status: 'verified', source: 'демореестр', updatedAt: '2026-10-20T12:00:00' })
    expect(wrapper.text()).toContain('Проверено по источнику')
    expect(wrapper.text()).toContain('Источник: демореестр, от 20 октября 2026')
    expect(wrapper.text()).not.toContain('Подлинность не проверена')
  })

  it('states an unknown validity period instead of guessing', async () => {
    const unknown = await mountItem({ validUntil: null })
    expect(unknown.text()).toContain('Срок действия не указан')

    const known = await mountItem({ validUntil: '2027-03-12T12:00:00' })
    expect(known.text()).toContain('Действует до 12 марта 2027')
    expect(known.text()).not.toContain('Срок действия не указан')
  })

  it('shows type, related items and issue date', async () => {
    const wrapper = await mountItem({
      fileType: 'jpg',
      related: ['Молоко 3,2%', 'Сливки'],
      issuedAt: '2026-03-12T12:00:00',
    })
    expect(wrapper.text()).toContain('JPG')
    expect(wrapper.text()).toContain('Относится к: Молоко 3,2%, Сливки')
    expect(wrapper.text()).toContain('Выдан 12 марта 2026')
  })

  it('marks restricted access with the label and a lock', async () => {
    const restricted = await mountItem({ visibility: 'restricted' })
    expect(restricted.text()).toContain('Доступ ограничен')

    const open = await mountItem({ visibility: 'public' })
    expect(open.text()).not.toContain('Доступ ограничен')
  })

  it('offers to open an available document and emits open', async () => {
    const wrapper = await mountItem()
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('open')).toHaveLength(1)
  })

  it('an unavailable document is unavailable: no open action and no viewed/verified look', async () => {
    const wrapper = await mountItem({ available: false, status: 'verified', source: 'демореестр' })
    expect(wrapper.text()).toContain('Документ недоступен')
    expect(wrapper.text()).not.toContain('Проверено по источнику')
    expect(wrapper.text()).not.toContain('Предоставлено поставщиком')
    expect(wrapper.text()).not.toContain('демореестр')
    expect(wrapper.find('button').exists()).toBe(false)
  })
})
