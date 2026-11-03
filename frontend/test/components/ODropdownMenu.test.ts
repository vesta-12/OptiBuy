import { afterEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { h, nextTick } from 'vue'
import ODropdownMenu from '~/components/ui/ODropdownMenu.vue'
import type { MenuItem } from '~/utils/menu'

// Reka renders menus into a portal on document.body, so assertions query `document`.
const flush = async () => {
  await nextTick()
  await new Promise(resolve => setTimeout(resolve, 0))
}

const trigger = () => h('button', { type: 'button' }, 'Действия')

const mountMenu = (items: MenuItem[]) => mountSuspended(ODropdownMenu, {
  props: { items, label: 'Действия с запросом' },
  slots: { trigger },
  attachTo: document.body,
})

// ArrowDown on the trigger opens the menu without relying on pointer events in happy-dom.
const open = async (wrapper: Awaited<ReturnType<typeof mountMenu>>) => {
  await wrapper.get('button').trigger('keydown', { key: 'ArrowDown' })
  await flush()
}

describe('ODropdownMenu', () => {
  afterEach(() => {
    document.body.replaceChildren()
  })

  it('renders only the trigger while closed, wired as a menu button', async () => {
    const wrapper = await mountMenu([{ id: 'copy', label: 'Скопировать текст' }])
    const button = wrapper.get('button')
    expect(button.text()).toBe('Действия')
    expect(button.attributes('aria-haspopup')).toBe('menu')
    expect(button.attributes('aria-expanded')).toBe('false')
    expect(document.querySelector('[role="menu"]')).toBeNull()
  })

  it('opens from the keyboard and renders items, label, separator, hint and checkbox state', async () => {
    const wrapper = await mountMenu([
      { type: 'label', id: 'group', label: 'Запрос' },
      { id: 'copy', label: 'Скопировать текст', icon: 'copy', hint: 'Для WhatsApp' },
      { id: 'open', label: 'Открыть закупку', to: '/purchases' },
      { id: 'show-done', label: 'Показывать завершённые', checked: true },
      { id: 'show-hidden', label: 'Показывать скрытые', checked: false },
      { type: 'separator', id: 'sep' },
      { id: 'delete', label: 'Удалить черновик', danger: true },
    ])
    await open(wrapper)

    const menu = document.querySelector('[role="menu"]')
    expect(menu).not.toBeNull()
    expect(menu!.getAttribute('aria-label')).toBe('Действия с запросом')
    expect(menu!.textContent).toContain('Запрос')
    expect(menu!.textContent).toContain('Для WhatsApp')
    expect(menu!.querySelector('[role="separator"]')).not.toBeNull()

    const items = Array.from(menu!.querySelectorAll('[role="menuitem"]'))
    expect(items.map(item => item.textContent?.trim())).toEqual([
      'Скопировать текстДля WhatsApp',
      'Открыть закупку',
      'Удалить черновик',
    ])
    expect(items[1]!.tagName).toBe('A')
    expect(items[1]!.getAttribute('href')).toBe('/purchases')
    expect(items[2]!.className).toContain('text-error')

    const checkboxes = Array.from(menu!.querySelectorAll('[role="menuitemcheckbox"]'))
    expect(checkboxes.map(item => item.getAttribute('aria-checked'))).toEqual(['true', 'false'])
    expect(checkboxes[0]!.querySelector('svg')).not.toBeNull()
  })

  it('runs onSelect when an item is chosen and closes the menu', async () => {
    const onSelect = vi.fn()
    const wrapper = await mountMenu([{ id: 'copy', label: 'Скопировать текст', onSelect }])
    await open(wrapper)

    document.querySelector<HTMLElement>('[role="menuitem"]')!.click()
    await flush()

    expect(onSelect).toHaveBeenCalledTimes(1)
    expect(document.querySelector('[role="menu"]')).toBeNull()
  })

  it('does not run onSelect for a disabled item', async () => {
    const onSelect = vi.fn()
    const wrapper = await mountMenu([{ id: 'send', label: 'Отправить', disabled: true, onSelect }])
    await open(wrapper)

    const item = document.querySelector<HTMLElement>('[role="menuitem"]')!
    expect(item.getAttribute('aria-disabled')).toBe('true')
    item.click()
    await flush()

    expect(onSelect).not.toHaveBeenCalled()
  })
})
