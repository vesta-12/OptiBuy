import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import ORequestCard from '~/components/domain/ORequestCard.vue'
import type { SupplierRequest } from '~/utils/purchase-view'

const text = 'Здравствуйте!\n• Кофе в зёрнах: 5 уп.'

const request = (patch: Partial<SupplierRequest> = {}): SupplierRequest => ({
  supplierId: 's1',
  supplierName: 'Поставщик А (демо)',
  status: 'prepared',
  channels: { whatsapp: '+7 700 000-00-01', phone: '+7 700 000-00-02', email: 'demo@example.com' },
  ...patch,
})

const mountCard = (props: Partial<SupplierRequest> = {}) =>
  mountSuspended(ORequestCard, { props: { request: request(props), modelValue: text } })

const buttonByText = (wrapper: Awaited<ReturnType<typeof mountCard>>, label: string) => {
  const found = wrapper.findAll('button').find(button => button.text().includes(label))
  if (!found) {
    throw new Error(`No button «${label}»`)
  }
  return found
}

describe('ORequestCard', () => {
  beforeEach(() => {
    useToast().toasts.value = []
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('shows the supplier, the editable text and the request status', async () => {
    const wrapper = await mountCard()
    expect(wrapper.get('h3').text()).toBe('Поставщик А (демо)')
    expect(wrapper.get('textarea').element.value).toBe(text)
    expect(wrapper.text()).toContain('Запрос подготовлен')
  })

  it('emits the edited text through v-model', async () => {
    const wrapper = await mountCard()
    await wrapper.get('textarea').setValue('Новый текст')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['Новый текст'])
  })

  describe('external channels (C-10)', () => {
    it('offers WhatsApp, phone and e-mail that exist in the profile, each in a new tab', async () => {
      const wrapper = await mountCard()
      const whatsapp = wrapper.get('a[href^="https://wa.me/"]')
      expect(whatsapp.attributes('href')).toBe(`https://wa.me/77000000001?text=${encodeURIComponent(text)}`)
      expect(wrapper.get('a[href="tel:+77000000002"]').exists()).toBe(true)
      const mail = wrapper.get('a[href^="mailto:demo@example.com"]')
      expect(mail.attributes('href')).toContain(`body=${encodeURIComponent(text)}`)
      expect(mail.attributes('href')).toContain('subject=')
      for (const link of wrapper.findAll('a')) {
        expect(link.attributes('target')).toBe('_blank')
        expect(link.attributes('rel')).toBe('noopener noreferrer')
      }
    })

    it('opening a channel does not emit «mark» and does not change the status', async () => {
      const wrapper = await mountCard()
      for (const link of wrapper.findAll('a')) {
        // The test only checks that the click has no side effects in the app; never navigate.
        link.element.addEventListener('click', event => event.preventDefault())
        await link.trigger('click')
      }
      expect(wrapper.findAll('a')).toHaveLength(3)
      expect(wrapper.emitted('mark')).toBeUndefined()
      expect(wrapper.text()).toContain('Запрос подготовлен')
      expect(wrapper.text()).toContain('статус не меняет')
    })

    it('does not invent channels: only e-mail when only e-mail is in the profile', async () => {
      const wrapper = await mountCard({ channels: { email: 'only@example.com' } })
      const hrefs = wrapper.findAll('a').map(link => link.attributes('href') ?? '')
      expect(hrefs).toHaveLength(1)
      expect(hrefs[0]).toMatch(/^mailto:only@example\.com/)
      expect(wrapper.text()).not.toContain('Открыть WhatsApp')
      expect(wrapper.text()).not.toContain('Позвонить')
    })

    it('offers only «Скопировать запрос» when the profile has no channels', async () => {
      const wrapper = await mountCard({ channels: {} })
      expect(wrapper.findAll('a')).toHaveLength(0)
      expect(buttonByText(wrapper, 'Скопировать запрос').exists()).toBe(true)
      expect(wrapper.text()).toContain('Контакты поставщика в профиле не указаны')
    })

    it('ignores empty or malformed channel values', async () => {
      const wrapper = await mountCard({ channels: { whatsapp: '', phone: 'нет', email: 'без-собаки' } })
      expect(wrapper.findAll('a')).toHaveLength(0)
    })
  })

  describe('copy', () => {
    // The Clipboard API is stubbed without `write`, so useClipboard takes its legacy path
    // (a temporary readonly textarea + document.execCommand('copy')); the stub records the text.
    const withLegacyCopy = async (execCommand: (copied: (text: string) => void) => boolean, run: () => Promise<void>) => {
      const originalExec = document.execCommand
      let recorded = ''
      document.execCommand = vi.fn(() => execCommand((value) => {
        recorded = value
      })) as typeof document.execCommand
      Object.defineProperty(navigator, 'clipboard', { value: {}, configurable: true })
      try {
        await run()
      }
      finally {
        document.execCommand = originalExec
        Reflect.deleteProperty(navigator, 'clipboard')
      }
      return recorded
    }
    const tempTextarea = () => document.querySelector<HTMLTextAreaElement>('textarea[readonly]')?.value ?? ''

    it('copies the current (edited) text and confirms with a toast, without marking anything', async () => {
      let emitted: unknown
      const copied = await withLegacyCopy((record) => {
        record(tempTextarea())
        return true
      }, async () => {
        const wrapper = await mountCard()
        await wrapper.get('textarea').setValue('Отредактированный запрос')
        await buttonByText(wrapper, 'Скопировать запрос').trigger('click')
        await flushPromises()
        emitted = wrapper.emitted('mark')
      })
      expect(copied).toBe('Отредактированный запрос')
      expect(useToast().toasts.value.map(item => item.title)).toContain('Скопировано')
      expect(emitted).toBeUndefined()
    })

    it('reports a failed copy instead of claiming success', async () => {
      await withLegacyCopy(() => {
        throw new Error('blocked')
      }, async () => {
        const wrapper = await mountCard()
        await buttonByText(wrapper, 'Скопировать запрос').trigger('click')
        await flushPromises()
      })
      const titles = useToast().toasts.value.map(item => item.title)
      expect(titles).toContain('Не удалось скопировать')
      expect(titles).not.toContain('Скопировано')
    })
  })

  describe('marking the result (C-11)', () => {
    it('prepared: the only mark is «Отметить как отправленный» → awaiting_confirmation', async () => {
      const wrapper = await mountCard()
      expect(wrapper.text()).not.toContain('отмечен вами')
      expect(wrapper.text()).not.toContain('Подтвердили')
      await buttonByText(wrapper, 'Отметить как отправленный').trigger('click')
      expect(wrapper.emitted('mark')).toEqual([['awaiting_confirmation']])
    })

    it('awaiting: «Подтвердили» / «Изменили условия» / «Отказ» emit their own status', async () => {
      const wrapper = await mountCard({ status: 'awaiting_confirmation' })
      expect(wrapper.text()).not.toContain('Отметить как отправленный')
      await buttonByText(wrapper, 'Подтвердили').trigger('click')
      await buttonByText(wrapper, 'Изменили условия').trigger('click')
      await buttonByText(wrapper, 'Отказ').trigger('click')
      expect(wrapper.emitted('mark')).toEqual([['confirmed_by_user'], ['changed_by_user'], ['declined_by_user']])
    })

    it('says that every status after «prepared» was marked by the user', async () => {
      for (const status of ['awaiting_confirmation', 'confirmed_by_user', 'changed_by_user', 'declined_by_user'] as const) {
        const wrapper = await mountCard({ status })
        expect(wrapper.text()).toContain('Статус отмечен вами, а не получен от поставщика')
      }
    })

    it('confirmed and declined are final: no more mark buttons', async () => {
      for (const status of ['confirmed_by_user', 'declined_by_user'] as const) {
        const wrapper = await mountCard({ status })
        expect(wrapper.text()).not.toContain('Отметить как отправленный')
        expect(wrapper.text()).not.toContain('Подтвердили')
      }
    })

    it('changed: asks to recalculate and allows marking the new version as sent', async () => {
      const wrapper = await mountCard({ status: 'changed_by_user' })
      expect(wrapper.text()).toContain('Внесите новые условия в закупку и пересчитайте')
      await buttonByText(wrapper, 'Отметить как отправленный заново').trigger('click')
      expect(wrapper.emitted('mark')).toEqual([['awaiting_confirmation']])
    })
  })
})
