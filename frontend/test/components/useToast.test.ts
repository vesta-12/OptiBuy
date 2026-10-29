import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { nextTick } from 'vue'
import OToaster from '~/components/ui/OToaster.vue'

const text = () => document.body.textContent ?? ''
const closeButtons = () => [...document.querySelectorAll<HTMLButtonElement>('button[aria-label="Закрыть"]')]
const settle = async () => {
  await nextTick()
  await nextTick()
  await nextTick()
}

describe('useToast', () => {
  beforeEach(() => {
    useToast().toasts.value = []
  })

  it('queues toasts with defaults and returns the id', () => {
    const { toasts, toast } = useToast()
    const id = toast({ title: 'Черновик изменён' })
    expect(toasts.value).toHaveLength(1)
    expect(toasts.value[0]).toMatchObject({ id, title: 'Черновик изменён', tone: 'info', duration: 5000 })
  })

  it('gives errors and actionable toasts a longer default duration, and honors an explicit one', () => {
    const { toasts, toast } = useToast()
    toast({ title: 'Ошибка', tone: 'error' })
    toast({ title: 'С действием', action: { label: 'Повторить', onClick: () => {} } })
    toast({ title: 'Явная длительность', duration: 1234 })
    expect(toasts.value.map(item => item.duration)).toEqual([8000, 10000, 1234])
  })

  it('creates unique ids and dismisses by id', () => {
    const { toasts, toast, dismiss } = useToast()
    const first = toast({ title: 'Первое' })
    const second = toast({ title: 'Второе' })
    expect(first).not.toBe(second)
    dismiss(first)
    expect(toasts.value.map(item => item.id)).toEqual([second])
  })

  it('shares one queue between callers', () => {
    useToast().toast({ title: 'Общее' })
    expect(useToast().toasts.value).toHaveLength(1)
  })
})

describe('OToaster', () => {
  beforeEach(() => {
    useToast().toasts.value = []
  })

  afterEach(() => {
    document.body.replaceChildren()
  })

  it('renders queued toasts in a labelled viewport with title and description', async () => {
    const wrapper = await mountSuspended(OToaster, { attachTo: document.body })
    useToast().toast({ title: 'Черновик сохранён', description: 'Это не подтверждённый заказ.', tone: 'success' })
    await settle()

    expect(text()).toContain('Черновик сохранён')
    expect(text()).toContain('Это не подтверждённый заказ.')
    expect(document.querySelector('[role="region"]')?.getAttribute('aria-label')).toBe('Уведомления (F8)')
    wrapper.unmount()
  })

  it('dismisses a toast through its close button', async () => {
    const wrapper = await mountSuspended(OToaster, { attachTo: document.body })
    useToast().toast({ title: 'Закрой меня' })
    await settle()
    expect(closeButtons()).toHaveLength(1)

    closeButtons()[0]!.click()
    await settle()

    expect(useToast().toasts.value).toHaveLength(0)
    expect(text()).not.toContain('Закрой меня')
    wrapper.unmount()
  })

  it('runs the action handler and closes the toast', async () => {
    let retried = 0
    const wrapper = await mountSuspended(OToaster, { attachTo: document.body })
    useToast().toast({
      title: 'Не удалось',
      tone: 'error',
      action: { label: 'Повторить', onClick: () => { retried += 1 } },
    })
    await settle()

    const action = [...document.querySelectorAll('button')].find(button => button.textContent?.trim() === 'Повторить')
    expect(action).toBeTruthy()
    action!.click()
    await settle()

    expect(retried).toBe(1)
    expect(useToast().toasts.value).toHaveLength(0)
    wrapper.unmount()
  })
})
