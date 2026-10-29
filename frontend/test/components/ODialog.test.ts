import { afterEach, describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { nextTick } from 'vue'
import ODialog from '~/components/ui/ODialog.vue'

// Reka renders dialogs into a portal on document.body, so assertions query `document`.
const flush = async () => {
  await nextTick()
  await new Promise(resolve => setTimeout(resolve, 0))
}

describe('ODialog', () => {
  afterEach(() => {
    document.body.replaceChildren()
  })

  it('renders nothing while closed', async () => {
    await mountSuspended(ODialog, { props: { open: false, title: 'Отметить запрос?' }, attachTo: document.body })
    expect(document.querySelector('[role="dialog"]')).toBeNull()
  })

  it('opens with an accessible title and description', async () => {
    await mountSuspended(ODialog, {
      props: { open: true, title: 'Отметить запрос?', description: 'Это ручная отметка.' },
      slots: { default: () => 'Содержимое' },
      attachTo: document.body,
    })
    await flush()

    const dialog = document.querySelector('[role="dialog"]')
    expect(dialog).not.toBeNull()
    const labelledBy = dialog!.getAttribute('aria-labelledby')
    expect(labelledBy).toBeTruthy()
    expect(document.getElementById(labelledBy!)?.textContent).toContain('Отметить запрос?')

    const describedBy = dialog!.getAttribute('aria-describedby')
    expect(describedBy).toBeTruthy()
    expect(document.getElementById(describedBy!)?.textContent).toContain('Это ручная отметка.')
    expect(dialog!.textContent).toContain('Содержимое')
  })

  it('does not point aria-describedby at a missing description', async () => {
    await mountSuspended(ODialog, { props: { open: true, title: 'Без описания' }, attachTo: document.body })
    await flush()
    expect(document.querySelector('[role="dialog"]')!.hasAttribute('aria-describedby')).toBe(false)
  })

  it('has a labelled close button and renders the footer slot', async () => {
    await mountSuspended(ODialog, {
      props: { open: true, title: 'Диалог' },
      slots: { footer: () => 'Подвал' },
      attachTo: document.body,
    })
    await flush()
    expect(document.querySelector('button[aria-label="Закрыть"]')).not.toBeNull()
    expect(document.querySelector('footer')?.textContent).toContain('Подвал')
  })

  it('closes on Escape and reports it through update:open', async () => {
    const wrapper = await mountSuspended(ODialog, {
      props: { open: true, title: 'Закрой меня' },
      attachTo: document.body,
    })
    await flush()
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flush()

    expect(wrapper.emitted('update:open')?.at(-1)).toEqual([false])
  })
})
